from __future__ import annotations

import hashlib
import logging
import ssl
import time
from dataclasses import dataclass
from importlib import resources
from typing import Literal
from urllib.parse import quote, urljoin, urlsplit, urlunsplit

import certifi
import httpx
from bs4 import BeautifulSoup

logger = logging.getLogger(__name__)

USER_AGENT = "SunehaBot/0.1 (+https://github.com/maroozm/suneha; educational notice aggregator)"


def build_ssl_context() -> ssl.SSLContext:
    """Create strict TLS context with certifi roots + Let's Encrypt Root YR cross-sign.

    Some .nic.in portals (e.g. jkssb.nic.in) serve Let's Encrypt Generation Y (YR1)
    short chains without the cross-sign intermediate to ISRG Root X1. Loading the
    official ISRG Root X1-signed Root YR intermediate preserves strict verification
    on Linux runners without disabling TLS checks.
    """
    ctx = ssl.create_default_context(cafile=certifi.where())
    try:
        cert_file = resources.files("suneha_scraper.certs").joinpath("root-yr-by-x1.pem")
        ctx.load_verify_locations(cadata=cert_file.read_text(encoding="utf-8"))
    except Exception as exc:
        logger.warning("Could not load bundled Root YR cross-sign PEM: %s", exc)
    return ctx


def normalize_url(base_url: str, href: str) -> str:
    """Resolve relative links and percent-encode raw spaces without double-encoding."""
    cleaned = href.strip()
    joined = urljoin(base_url, cleaned)
    parts = urlsplit(joined)
    encoded_path = quote(parts.path, safe="/:@!$&'()*+,;=-._~%")
    encoded_query = quote(parts.query, safe="=&:@!$'()*+,;/-._~%?")
    return urlunsplit((parts.scheme, parts.netloc, encoded_path, encoded_query, ""))


def make_notice_id(canonical_url: str) -> str:
    """Deterministic 16-char ID so overlapping feeds deduplicate cleanly."""
    return hashlib.sha256(canonical_url.encode("utf-8")).hexdigest()[:16]


@dataclass(frozen=True)
class PageFetchResult:
    not_modified: bool
    html: str | None
    last_modified: str | None
    etag: str | None
    content_length: int | None = None


@dataclass(frozen=True)
class PdfDownloadResult:
    data: bytes
    last_modified: str | None


class IndiaRelayTransport(httpx.BaseTransport):
    """Transparently tunnels GET/HEAD requests through the Vercel Mumbai (`bom1`) HTTPS relay.

    Preserves canonical `https://jkpsc.nic.in/...` URLs at the caller layer so notice IDs,
    `official_url` fields, and streaming PDF downloads work identically to direct connections.
    """

    def __init__(
        self,
        relay_url: str,
        relay_key: str,
        inner: httpx.BaseTransport | None = None,
    ) -> None:
        self._relay_url = relay_url.strip()
        self._relay_key = relay_key.strip()
        self._inner = inner or httpx.HTTPTransport()

    def handle_request(self, request: httpx.Request) -> httpx.Response:
        target_str = str(request.url)
        sep = "&" if "?" in self._relay_url else "?"
        relayed_url = f"{self._relay_url}{sep}url={quote(target_str, safe='')}"

        fwd_headers: dict[str, str] = {
            "Authorization": f"Bearer {self._relay_key}",
            "User-Agent": request.headers.get("User-Agent", USER_AGENT),
        }
        for hdr in ("If-Modified-Since", "If-None-Match", "Cache-Control"):
            val = request.headers.get(hdr)
            if val:
                fwd_headers[hdr] = val

        relayed_req = httpx.Request(
            method=request.method,
            url=relayed_url,
            headers=fwd_headers,
            extensions=request.extensions,
        )
        resp = self._inner.handle_request(relayed_req)
        upstream_cl = resp.headers.get("x-upstream-content-length")
        if upstream_cl and (
            "content-length" not in resp.headers
            or (request.method.upper() == "HEAD" and resp.headers.get("content-length") == "0")
        ):
            raw_headers = [
                (k, v)
                for k, v in resp.headers.raw
                if k.lower() != b"content-length"
            ]
            raw_headers.append((b"content-length", upstream_cl.encode("ascii")))
            return httpx.Response(
                status_code=resp.status_code,
                headers=raw_headers,
                stream=resp.stream,
                extensions=resp.extensions,
            )
        return resp

    def close(self) -> None:
        self._inner.close()


def create_http_client(
    timeout_seconds: float = 30.0,
    *,
    proxy_url: str | None = None,
    relay_url: str | None = None,
    relay_key: str | None = None,
    connect_timeout_seconds: float = 20.0,
) -> httpx.Client:
    ssl_ctx = build_ssl_context()
    timeout = httpx.Timeout(timeout_seconds, connect=connect_timeout_seconds)
    if relay_url and relay_key:
        return httpx.Client(
            transport=IndiaRelayTransport(relay_url, relay_key),
            timeout=timeout,
            follow_redirects=True,
            headers={"User-Agent": USER_AGENT},
        )
    if proxy_url:
        return httpx.Client(
            proxy=proxy_url,
            verify=ssl_ctx,
            timeout=timeout,
            follow_redirects=True,
            headers={"User-Agent": USER_AGENT},
        )
    # Force IPv4 (0.0.0.0) because some .nic.in portals (e.g. jkpsc.nic.in) publish broken IPv6
    # AAAA records that hang 16s or raise Errno 101 while IPv4 connects in <1s.
    transport = httpx.HTTPTransport(verify=ssl_ctx, local_address="0.0.0.0")
    return httpx.Client(
        transport=transport,
        timeout=timeout,
        follow_redirects=True,
        headers={"User-Agent": USER_AGENT},
    )


def _parse_content_length(raw: str | None) -> int | None:
    if not raw:
        return None
    cleaned = raw.strip()
    return int(cleaned) if cleaned.isdigit() else None


def fetch_page(
    client: httpx.Client,
    url: str,
    last_modified: str | None = None,
    etag: str | None = None,
    retries: int = 3,
) -> PageFetchResult:
    """Fetch HTML with conditional GET (If-Modified-Since / If-None-Match) and retries."""
    headers: dict[str, str] = {}
    if last_modified:
        headers["If-Modified-Since"] = last_modified
    if etag:
        headers["If-None-Match"] = etag

    last_exc: Exception | None = None
    for attempt in range(1, retries + 1):
        try:
            resp = client.get(url, headers=headers)
            content_length = _parse_content_length(resp.headers.get("Content-Length"))
            if resp.status_code == 304:
                return PageFetchResult(
                    not_modified=True,
                    html=None,
                    last_modified=resp.headers.get("Last-Modified") or last_modified,
                    etag=resp.headers.get("ETag") or etag,
                    content_length=content_length,
                )
            resp.raise_for_status()
            last_mod = resp.headers.get("Last-Modified")
            resp_etag = resp.headers.get("ETag")
            # Dynamic ASP.NET portals (e.g. jkpsc.nic.in) omit Last-Modified/ETag and emit slightly
            # different Content-Length on HEAD vs GET; record HEAD's Content-Length so the Cloudflare
            # Worker HEAD watcher compares HEAD-to-HEAD consistently.
            if not last_mod and not resp_etag:
                try:
                    head_resp = client.head(url)
                    if head_resp.status_code == 200:
                        head_cl = _parse_content_length(head_resp.headers.get("Content-Length"))
                        if head_cl is not None:
                            content_length = head_cl
                except httpx.HTTPError:
                    pass
            return PageFetchResult(
                not_modified=False,
                html=resp.text,
                last_modified=last_mod,
                etag=resp_etag,
                content_length=content_length,
            )
        except (httpx.HTTPError, httpx.TimeoutException) as exc:
            last_exc = exc
            if attempt < retries:
                sleep_s = 2**attempt
                logger.warning(
                    "Fetch %s failed (attempt %d/%d): %s; retrying in %ds",
                    url,
                    attempt,
                    retries,
                    exc,
                    sleep_s,
                )
                time.sleep(sleep_s)
    raise RuntimeError(f"Failed to fetch {url} after {retries} attempts: {last_exc}") from last_exc


def is_coeju_det_url(url: str) -> bool:
    """Return True for Controller of Examinations JU ASP.NET WebForms `det.aspx` download popups."""
    parts = urlsplit(url.strip())
    host = parts.netloc.lower()
    return (host == "coeju.com" or host.endswith(".coeju.com")) and parts.path.lower().endswith(
        "/det.aspx"
    )


def _extract_coeju_post_fields(html: str) -> dict[str, str] | None:
    soup = BeautifulSoup(html, "html.parser")
    if soup.find(id="Button1") is None and soup.find("input", {"name": "Button1"}) is None:
        return None
    fields: dict[str, str] = {"Button1": "DOWNLOAD"}
    for name in ("__VIEWSTATE", "__VIEWSTATEGENERATOR", "__EVENTVALIDATION"):
        inp = soup.find("input", {"name": name})
        if inp is not None and inp.get("value") is not None:
            fields[name] = str(inp.get("value"))
    if "__VIEWSTATE" not in fields:
        return None
    return fields


def head_pdf_metadata(client: httpx.Client, url: str) -> tuple[str | None, int | None]:
    """Lightweight HEAD check to detect silent PDF overwrites without re-downloading."""
    if is_coeju_det_url(url):
        return None, None
    try:
        resp = client.head(url)
        if resp.status_code == 200:
            lm = resp.headers.get("Last-Modified")
            cl = resp.headers.get("Content-Length")
            return lm, int(cl) if cl and cl.isdigit() else None
    except httpx.HTTPError:
        pass
    return None, None


LivenessStatus = Literal["alive", "missing", "error"]


def _probe_pdf_once(client: httpx.Client, url: str, site_key: str) -> LivenessStatus:
    """Perform a single lightweight liveness check for an official notice PDF URL."""
    if is_coeju_det_url(url):
        try:
            resp = client.get(url)
            if resp.status_code in (404, 410):
                return "missing"
            if resp.status_code != 200:
                return "error"
            text = resp.text
            if 'id="Button1"' in text or 'name="Button1"' in text:
                return "alive"
            if 'id="form1"' in text and 'id="lbldata"' in text:
                return "missing"
            return "error"
        except (httpx.HTTPError, httpx.TimeoutException):
            return "error"

    is_jkpsc_downloader = (
        site_key.strip().lower() == "jkpsc" or "downloader1.ashx" in url.lower()
    )
    try:
        resp = client.head(url)
        status = resp.status_code

        if status in (404, 410):
            return "missing"

        if status in (405, 501):
            # Fallback for servers that reject HEAD: read only the first 16 bytes.
            with client.stream("GET", url, headers={"Range": "bytes=0-15"}) as get_resp:
                get_status = get_resp.status_code
                if get_status in (404, 410):
                    return "missing"
                if get_status not in (200, 206):
                    return "error"
                ct = (get_resp.headers.get("Content-Type") or "").lower()
                cd = (get_resp.headers.get("Content-Disposition") or "").lower()
                cl = _parse_content_length(get_resp.headers.get("Content-Length"))
                if is_jkpsc_downloader and cl == 0 and "filename" not in cd:
                    return "missing"
                if "text/html" in ct:
                    return "error"
                sample = b""
                for chunk in get_resp.iter_bytes(chunk_size=64):
                    sample += chunk
                    if len(sample) >= 16:
                        break
                if sample.lstrip()[:5].startswith(b"%PDF-"):
                    return "alive"
                if is_jkpsc_downloader and len(sample) == 0 and "filename" not in cd:
                    return "missing"
                return "error"

        if status != 200:
            return "error"

        ct = (resp.headers.get("Content-Type") or "").lower()
        cd = (resp.headers.get("Content-Disposition") or "").lower()
        cl = _parse_content_length(resp.headers.get("Content-Length"))

        # JKPSC Downloader1.ashx returns HTTP 200 with Content-Length: 0 and no filename
        # when an nid does not exist or has been removed.
        if is_jkpsc_downloader:
            if cl == 0 and "filename" not in cd:
                return "missing"
            if "text/html" in ct:
                return "error"
            if (cl is not None and cl > 0) or "filename" in cd or "pdf" in ct:
                return "alive"
            return "error"

        # Standard static PDF hosting (e.g., JKSSB)
        if "text/html" in ct:
            return "error"
        if cl == 0:
            return "error"
        return "alive"
    except (httpx.HTTPError, httpx.TimeoutException):
        return "error"


def probe_pdf_liveness(
    client: httpx.Client,
    url: str,
    site_key: str = "",
    *,
    confirm_delay_seconds: float = 2.0,
) -> LivenessStatus:
    """Check whether an official notice PDF is still live, definitively missing, or inconclusive.

    Transient server/network errors (5xx, 403, timeouts, HTML maintenance pages) always return
    `'error'` so temporary portal outages never delete valid notices. A `'missing'` verdict is
    immediately double-checked once to rule out a fleeting load-balancer blip.
    """
    first = _probe_pdf_once(client, url, site_key)
    if first != "missing":
        return first
    if confirm_delay_seconds > 0:
        time.sleep(confirm_delay_seconds)
    second = _probe_pdf_once(client, url, site_key)
    return "missing" if second == "missing" else second


def download_pdf(
    client: httpx.Client,
    url: str,
    max_bytes: int,
    retries: int = 3,
) -> PdfDownloadResult:
    """Download PDF with streaming size cap and %PDF magic-header verification.

    Supports both direct PDF URLs (GET) and COEJU ASP.NET WebForms `det.aspx` download popups
    (GET form tokens -> streaming POST `Button1=DOWNLOAD`).
    """
    last_exc: Exception | None = None
    coeju_det = is_coeju_det_url(url)
    for attempt in range(1, retries + 1):
        try:
            if coeju_det:
                page_resp = client.get(url)
                page_resp.raise_for_status()
                post_fields = _extract_coeju_post_fields(page_resp.text)
                if not post_fields:
                    raise ValueError(f"COEJU det.aspx page has no DOWNLOAD form button: {url}")
                stream_ctx = client.stream("POST", url, data=post_fields)
            else:
                stream_ctx = client.stream("GET", url)

            with stream_ctx as resp:
                resp.raise_for_status()
                chunks: list[bytes] = []
                total = 0
                for chunk in resp.iter_bytes():
                    total += len(chunk)
                    if total > max_bytes:
                        raise ValueError(f"PDF exceeds max size ({max_bytes} bytes): {url}")
                    chunks.append(chunk)
                data = b"".join(chunks)
                if not data.lstrip()[:5].startswith(b"%PDF-"):
                    raise ValueError(
                        f"Downloaded content is not a valid PDF (%PDF- missing): {url}"
                    )
                return PdfDownloadResult(
                    data=data,
                    last_modified=resp.headers.get("Last-Modified"),
                )
        except (httpx.HTTPError, httpx.TimeoutException) as exc:
            last_exc = exc
            if attempt < retries:
                sleep_s = 2**attempt
                logger.warning(
                    "PDF download %s failed (attempt %d/%d): %s; retrying in %ds",
                    url,
                    attempt,
                    retries,
                    exc,
                    sleep_s,
                )
                time.sleep(sleep_s)
    raise RuntimeError(
        f"Failed to download PDF {url} after {retries} attempts: {last_exc}"
    ) from last_exc
