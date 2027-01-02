import assert from "node:assert/strict";
import { PassThrough } from "node:stream";
import { describe, it } from "node:test";
import {
  constantTimeTokenEqual,
  createRelayHandler,
  isAllowedOfficialHost,
} from "../api/relay.mjs";

function makeFakeRequestImpl(responder) {
  return function fakeHttpsRequest(url, options, callback) {
    const req = new PassThrough();
    req.end = () => {
      queueMicrotask(() => {
        try {
          const res = responder(url, options);
          callback(res);
        } catch (err) {
          req.emit("error", err);
        }
      });
    };
    return req;
  };
}

describe("india-relay security and allowlist", () => {
  it("allows official Indian gov/academic domains and blocks arbitrary hosts or raw IPs", () => {
    assert.equal(isAllowedOfficialHost("jkpsc.nic.in"), true);
    assert.equal(isAllowedOfficialHost("jkssb.nic.in"), true);
    assert.equal(isAllowedOfficialHost("jk.gov.in"), true);
    assert.equal(isAllowedOfficialHost("jammuuniversity.ac.in"), true);
    assert.equal(isAllowedOfficialHost("kashmiruniversity.net"), true);

    assert.equal(isAllowedOfficialHost("nic.in"), false);
    assert.equal(isAllowedOfficialHost("evil-nic.in"), false);
    assert.equal(isAllowedOfficialHost("example.com"), false);
    assert.equal(isAllowedOfficialHost("45.127.74.22"), false);
    assert.equal(isAllowedOfficialHost("127.0.0.1"), false);
  });

  it("enforces constant-time bearer auth, method restrictions, and domain allowlist", async () => {
    const handler = createRelayHandler({ relayKey: "top-secret-relay-key", region: "bom1" });

    const postResp = await handler(
      new Request("https://relay.example.app/api/relay?url=https://jkpsc.nic.in/", {
        method: "POST",
      })
    );
    assert.equal(postResp.status, 405);

    const noAuth = await handler(
      new Request("https://relay.example.app/api/relay?url=https://jkpsc.nic.in/")
    );
    assert.equal(noAuth.status, 401);

    const badAuth = await handler(
      new Request("https://relay.example.app/api/relay?url=https://jkpsc.nic.in/", {
        headers: { Authorization: "Bearer wrong-key" },
      })
    );
    assert.equal(badAuth.status, 401);

    const health = await handler(
      new Request("https://relay.example.app/api/relay?health=1", {
        headers: { Authorization: "Bearer top-secret-relay-key" },
      })
    );
    assert.equal(health.status, 200);
    assert.deepEqual(await health.json(), { status: "ok", region: "bom1" });

    const forbidden = await handler(
      new Request("https://relay.example.app/api/relay?url=https://google.com/", {
        headers: { Authorization: "Bearer top-secret-relay-key" },
      })
    );
    assert.equal(forbidden.status, 403);
    assert.equal(constantTimeTokenEqual("abc", "abc"), true);
    assert.equal(constantTimeTokenEqual("abc", "xyz"), false);
  });
});

describe("india-relay IPv4 HEAD and streaming GET", () => {
  it("forces family:4 IPv4, preserves X-Upstream-Content-Length on HEAD, and streams PDFs on GET", async () => {
    const seenOptions = [];
    const fakeReqImpl = makeFakeRequestImpl((url, options) => {
      seenOptions.push({
        url: url.toString(),
        family: options.family,
        method: options.method,
        headers: options.headers,
      });
      const stream = new PassThrough();
      stream.statusCode = options.headers?.Range ? 206 : 200;
      stream.headers = {
        "content-type": "application/pdf",
        "content-length": options.headers?.Range ? "16" : "1639214",
        ...(options.headers?.Range ? { "content-range": "bytes 0-15/1639214" } : {}),
        "content-disposition":
          "attachment;filename=Assistant Professor Deficiency Notice 08_12_2026.pdf",
      };
      if (options.method === "GET") {
        stream.end(Buffer.from("%PDF-1.7 sample pdf payload"));
      } else {
        stream.end();
      }
      return stream;
    });

    const handler = createRelayHandler({
      relayKey: "relay-secret",
      region: "bom1",
      requestImpl: fakeReqImpl,
    });

    const target = encodeURIComponent(
      "https://jkpsc.nic.in/Pdf/Downloader1.ashx?nid=18060&type=n"
    );

    const headResp = await handler(
      new Request(`https://relay.example.app/api/relay?url=${target}`, {
        method: "HEAD",
        headers: { Authorization: "Bearer relay-secret" },
      })
    );
    assert.equal(headResp.status, 200);
    assert.equal(headResp.headers.get("X-Relay-Region"), "bom1");
    assert.equal(headResp.headers.get("X-Upstream-Content-Length"), "1639214");
    assert.match(headResp.headers.get("Content-Disposition") ?? "", /08_12_2026\.pdf/);
    assert.equal(seenOptions[0].family, 4);
    assert.equal(seenOptions[0].method, "HEAD");

    const getResp = await handler(
      new Request(`https://relay.example.app/api/relay?url=${target}`, {
        method: "GET",
        headers: { Authorization: "Bearer relay-secret" },
      })
    );
    assert.equal(getResp.status, 200);
    const bytes = Buffer.from(await getResp.arrayBuffer());
    assert.equal(bytes.toString("utf8"), "%PDF-1.7 sample pdf payload");
    assert.equal(seenOptions[1].family, 4);
    assert.equal(seenOptions[1].method, "GET");
  });
});
