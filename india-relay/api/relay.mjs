import crypto from "node:crypto";
import dns from "node:dns";
import https from "node:https";
import net from "node:net";
import { Readable } from "node:stream";
import tls from "node:tls";

const RELAY_USER_AGENT =
  "SunehaBot/0.1 (+https://github.com/maroozm/suneha; educational notice aggregator)";
const UPSTREAM_ATTEMPT_TIMEOUT_MS = 14_000;
const MAX_UPSTREAM_ATTEMPTS = 2;
const MAX_REDIRECTS = 5;
const DNS_CACHE_TTL_MS = 5 * 60 * 1000;

// ISRG Root X1 cross-signed Let's Encrypt Root YR intermediate required by .nic.in portals
const ROOT_YR_BY_X1_PEM = `-----BEGIN CERTIFICATE-----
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
-----END CERTIFICATE-----`;

const CA_BUNDLE = [...tls.rootCertificates, ROOT_YR_BY_X1_PEM];

const ALLOWED_SUFFIXES = [
  ".nic.in",
  ".gov.in",
  ".ac.in",
  ".edu.in",
  ".org.in",
];
const ALLOWED_EXACT_OR_SUBDOMAINS = ["kashmiruniversity.net"];

const ipv4Cache = new Map();

export function isAllowedOfficialHost(rawHostname) {
  if (typeof rawHostname !== "string") return false;
  const host = rawHostname.trim().toLowerCase().replace(/\.$/, "");
  if (!host || host.includes(":") || /^\d+\.\d+\.\d+\.\d+$/.test(host)) {
    return false;
  }
  if (
    ALLOWED_EXACT_OR_SUBDOMAINS.some(
      (domain) => host === domain || host.endsWith(`.${domain}`)
    )
  ) {
    return true;
  }
  return ALLOWED_SUFFIXES.some((suffix) => host.endsWith(suffix) && host.length > suffix.length);
}

export function constantTimeTokenEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || !a || !b) return false;
  const digestA = crypto.createHash("sha256").update(a, "utf8").digest();
  const digestB = crypto.createHash("sha256").update(b, "utf8").digest();
  return crypto.timingSafeEqual(digestA, digestB);
}

async function resolveViaDohJson(endpointUrl, hostname) {
  const url = `${endpointUrl}?name=${encodeURIComponent(hostname)}&type=A`;
  const resp = await fetch(url, {
    headers: { Accept: "application/dns-json" },
    signal: AbortSignal.timeout(3500),
  });
  if (!resp.ok) {
    throw new Error(`DoH HTTP ${resp.status}`);
  }
  const data = await resp.json();
  const answers = Array.isArray(data?.Answer) ? data.Answer : [];
  for (const ans of answers) {
    if (ans?.type === 1 && typeof ans.data === "string" && net.isIPv4(ans.data.trim())) {
      return ans.data.trim();
    }
  }
  throw new Error(`No IPv4 A record in DoH response for ${hostname}`);
}

async function resolveViaPublicUdp(servers, hostname) {
  const resolver = new dns.promises.Resolver({ timeout: 2500, tries: 1 });
  resolver.setServers(servers);
  const addrs = await resolver.resolve4(hostname);
  const first = addrs.find((ip) => net.isIPv4(ip));
  if (!first) {
    throw new Error(`No IPv4 from UDP resolver for ${hostname}`);
  }
  return first;
}

/**
 * Resolves an official Indian hostname to an IPv4 address quickly from Mumbai (`bom1`).
 *
 * Some state nameservers (e.g. `ns3.jk.gov.in` dead while `ns1/ns2.jk.gov.in` are India-only)
 * cause AWS Lambda's default `/etc/resolv.conf` (`timeout:5 attempts:2`) to stall for 10.0s.
 * Racing Cloudflare/Google Mumbai DoH + UDP + system DNS resolves `*.jk.gov.in` in <50ms.
 */
export async function resolveOfficialHostIPv4(hostname) {
  const key = hostname.trim().toLowerCase();
  const cached = ipv4Cache.get(key);
  if (cached && cached.expiresAt > Date.now()) {
    return cached.ip;
  }

  const ip = await Promise.any([
    resolveViaDohJson("https://1.1.1.1/dns-query", key),
    resolveViaDohJson("https://dns.google/resolve", key),
    resolveViaPublicUdp(["1.1.1.1", "8.8.8.8"], key),
    dns.promises.lookup(key, { family: 4 }).then((r) => r.address),
  ]);

  ipv4Cache.set(key, { ip, expiresAt: Date.now() + DNS_CACHE_TTL_MS });
  return ip;
}

function singleRequestIPv4(
  targetUrl,
  method,
  headers,
  resolvedIp,
  timeoutMs,
  requestImpl = https.request
) {
  return new Promise((resolve, reject) => {
    const opts = {
      method,
      family: 4,
      servername: targetUrl.hostname,
      ca: CA_BUNDLE,
      headers,
      timeout: timeoutMs,
    };
    if (resolvedIp) {
      opts.lookup = (_hostname, lookupOpts, cb) => {
        if (typeof lookupOpts === "function") {
          lookupOpts(null, resolvedIp, 4);
        } else if (lookupOpts && lookupOpts.all) {
          cb(null, [{ address: resolvedIp, family: 4 }]);
        } else {
          cb(null, resolvedIp, 4);
        }
      };
    }

    const req = requestImpl(targetUrl, opts, (res) => resolve(res));
    req.on("timeout", () => {
      req.destroy(new Error(`Upstream timeout after ${timeoutMs}ms`));
    });
    req.on("error", reject);
    req.end();
  });
}

async function requestOnceIPv4(targetUrl, method, headers, requestImpl = https.request) {
  let resolvedIp = null;
  if (requestImpl === https.request) {
    try {
      resolvedIp = await resolveOfficialHostIPv4(targetUrl.hostname);
    } catch {
      resolvedIp = null;
    }
  }

  let lastErr;
  for (let attempt = 1; attempt <= MAX_UPSTREAM_ATTEMPTS; attempt++) {
    try {
      return await singleRequestIPv4(
        targetUrl,
        method,
        headers,
        resolvedIp,
        UPSTREAM_ATTEMPT_TIMEOUT_MS,
        requestImpl
      );
    } catch (err) {
      lastErr = err;
      if (attempt === MAX_UPSTREAM_ATTEMPTS || requestImpl !== https.request) {
        throw err;
      }
    }
  }
  throw lastErr;
}

export async function fetchUpstreamIPv4(
  initialUrl,
  method,
  headers,
  requestImpl = https.request
) {
  let currentUrl = new URL(initialUrl);
  for (let hop = 0; hop <= MAX_REDIRECTS; hop++) {
    if (currentUrl.protocol !== "https:" || !isAllowedOfficialHost(currentUrl.hostname)) {
      throw new Error(`Disallowed target URL: ${currentUrl.origin}`);
    }
    const res = await requestOnceIPv4(currentUrl, method, headers, requestImpl);
    const status = res.statusCode ?? 502;
    const location = res.headers.location;
    if ([301, 302, 303, 307, 308].includes(status) && location) {
      res.resume();
      if (hop === MAX_REDIRECTS) {
        throw new Error("Too many upstream redirects");
      }
      const nextUrl = new URL(location, currentUrl);
      if (nextUrl.protocol === "http:" && isAllowedOfficialHost(nextUrl.hostname)) {
        nextUrl.protocol = "https:";
      }
      currentUrl = nextUrl;
      continue;
    }
    return { res, finalUrl: currentUrl.toString() };
  }
  throw new Error("Redirect loop");
}

export function createRelayHandler({
  relayKey = process.env.INDIA_RELAY_KEY,
  region = process.env.VERCEL_REGION || "local",
  requestImpl = https.request,
} = {}) {
  return async function handleRelay(request) {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return Response.json({ error: "Method Not Allowed" }, { status: 405 });
    }

    if (!relayKey) {
      return Response.json({ error: "INDIA_RELAY_KEY is not configured" }, { status: 500 });
    }

    const authHeader = request.headers.get("authorization") ?? "";
    const match = authHeader.match(/^Bearer\s+(.+)$/i);
    if (!match?.[1] || !constantTimeTokenEqual(match[1].trim(), relayKey)) {
      return Response.json({ error: "Unauthorized" }, { status: 401 });
    }

    const reqUrl = new URL(request.url);
    if (reqUrl.searchParams.get("health") === "1") {
      return Response.json({ status: "ok", region });
    }

    const rawTarget = reqUrl.searchParams.get("url")?.trim();
    if (!rawTarget) {
      return Response.json({ error: "Missing 'url' query parameter" }, { status: 400 });
    }

    let parsedTarget;
    try {
      parsedTarget = new URL(rawTarget);
    } catch {
      return Response.json({ error: "Invalid target URL" }, { status: 400 });
    }

    if (parsedTarget.protocol === "http:" && isAllowedOfficialHost(parsedTarget.hostname)) {
      parsedTarget.protocol = "https:";
    }
    if (parsedTarget.protocol !== "https:" || !isAllowedOfficialHost(parsedTarget.hostname)) {
      return Response.json(
        { error: "Target domain is not in the official .nic.in/.gov.in/.ac.in allowlist" },
        { status: 403 }
      );
    }

    const upstreamReqHeaders = {
      "User-Agent": request.headers.get("user-agent") || RELAY_USER_AGENT,
      "Accept-Encoding": "identity",
      "Cache-Control": "no-cache",
    };
    const ifMod = request.headers.get("if-modified-since");
    if (ifMod) upstreamReqHeaders["If-Modified-Since"] = ifMod;
    const ifNone = request.headers.get("if-none-match");
    if (ifNone) upstreamReqHeaders["If-None-Match"] = ifNone;
    const rangeHdr = request.headers.get("range");
    if (rangeHdr) upstreamReqHeaders["Range"] = rangeHdr;

    try {
      const { res: upstreamRes, finalUrl } = await fetchUpstreamIPv4(
        parsedTarget.toString(),
        request.method,
        upstreamReqHeaders,
        requestImpl
      );

      const status = upstreamRes.statusCode ?? 502;
      const outHeaders = new Headers();
      outHeaders.set("Cache-Control", "no-store");
      outHeaders.set("X-Relay-Region", region);
      outHeaders.set("X-Upstream-Status", String(status));
      outHeaders.set("X-Upstream-Final-Url", finalUrl);

      for (const name of [
        "content-type",
        "content-disposition",
        "content-length",
        "content-range",
        "last-modified",
        "etag",
        "accept-ranges",
      ]) {
        const val = upstreamRes.headers[name];
        if (typeof val === "string" && val.length > 0) {
          outHeaders.set(name, val);
        }
      }

      const upstreamLen = upstreamRes.headers["content-length"];
      if (typeof upstreamLen === "string" && upstreamLen.length > 0) {
        outHeaders.set("X-Upstream-Content-Length", upstreamLen);
      }

      if (request.method === "HEAD" || status === 204 || status === 304) {
        upstreamRes.resume();
        return new Response(null, { status, headers: outHeaders });
      }

      return new Response(Readable.toWeb(upstreamRes), {
        status,
        headers: outHeaders,
      });
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      console.error(
        JSON.stringify({
          event: "relay_upstream_error",
          target: parsedTarget.origin + parsedTarget.pathname,
          method: request.method,
          error: message,
          region,
        })
      );
      return Response.json(
        { error: "Upstream fetch failed", detail: message, region },
        { status: 502 }
      );
    }
  };
}

export default {
  fetch(request) {
    return createRelayHandler()(request);
  },
};
