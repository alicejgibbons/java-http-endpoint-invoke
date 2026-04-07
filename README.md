# Service Invocation - HTTPEndpoint Issue Reproduction

This sample demonstrates the hop-by-hop header forwarding issue when using Java HttpClient with HTTP/2 to invoke Dapr HTTPEndpoint resources pointing to HTTPS endpoints.

## Root Cause Analysis

The issue is caused by an interaction between three components:

1. **Java HttpClient behavior (by design)**
   - When `HttpClient` is configured with `HTTP_2` and the target URL is plain HTTP (`http://localhost:3500`, the Dapr sidecar), it cannot use HTTP/2 directly because h2c upgrade is required for HTTP/2 over plain HTTP.
   - Java automatically injects hop-by-hop headers into the request:
     - `Connection: Upgrade, HTTP2-Settings`
     - `Upgrade: h2c`
     - `HTTP2-Settings: AAMAAABkAAQAAP_`
   - This is standard, correct behavior per RFC 7230 and the HTTP/2 spec.

2. **Dapr sidecar behavior (bug)**
   - Dapr receives the request on `http://localhost:3500/v1.0/invoke/...` and correctly ignores the `Upgrade: h2c` header for its own processing.
   - However, when Dapr forwards the request to the upstream HTTPS endpoint, it currently copies all headers, including the hop-by-hop headers.
   - Specifically, Dapr forwards `Upgrade: h2c` and `Connection: Upgrade` downstream, which are not valid across a TLS connection.

3. **Upstream HTTPS rejection**
   - The upstream HTTPS server receives `Upgrade: h2c` on an HTTPS/TLS connection.
   - Per RFC 7540, the h2c upgrade is strictly defined for plain HTTP only and is explicitly forbidden over TLS.
   - Go's HTTP/2 implementation rejects this with:
     - `http2: invalid Upgrade request header: ["h2c"]`

## Why This Is a Dapr Bug

RFC 7230, Section 6.1 defines `Upgrade`, `Connection`, and related headers as hop-by-hop headers. Any HTTP intermediary or proxy MUST strip these headers before forwarding a request to the next hop. They are valid only for the immediate connection between two parties, and they must not be propagated downstream.

### Expected behavior

Java → Dapr:
- `POST ... HTTP/1.1`
- `Upgrade: h2c` ← Dapr reads, acts, strips
- `Connection: Upgrade` ← Dapr reads, acts, strips

Dapr → Upstream:
- `POST ... HTTP/1.1`
- `Content-Type: ...`
- ✅ No `Upgrade`
- ✅ No `Connection`

### Current incorrect behavior

Dapr → Upstream:
- `POST ... HTTP/1.1`
- `Upgrade: h2c` ← forwarded incorrectly
- `Connection: Upgrade` ← forwarded incorrectly

## Suggested Fix for Dapr

Dapr should strip hop-by-hop headers before forwarding requests to upstream endpoints. At minimum, it should remove:

- `Upgrade`
- `Connection`
- `HTTP2-Settings`
- `TE`
- `Trailers`
- `Keep-Alive`
- `Transfer-Encoding`
- `Proxy-Authorization`

Additionally, Dapr must remove any headers listed in the `Connection` header value, as required by RFC 7230: "Intermediaries MUST remove or replace any received connection option before forwarding the message."

This is a standard proxy requirement and should not affect any other headers or functionality.

## Architecture

```
┌──────────────────────┐
│  Checkout Service    │
│  (Java HttpClient    │
│   with HTTP_2)       │
└──────────┬───────────┘
           │ POST to :3500/v1.0/invoke/external-api/method/get
           │ Headers: Upgrade: h2c, Connection: Upgrade, etc.
           ▼
┌──────────────────────────────────┐
│  Dapr Sidecar (localhost:3500)   │
│  ❌ Forwards hop-by-hop headers  │
└──────────┬───────────────────────┘
           │ Routes to https://httpbin.org/get
           │ ❌ Includes: Upgrade: h2c, Connection: Upgrade
           ▼
┌──────────────────────────────────┐
│  HTTPS Endpoint (httpbin.org)    │
│  ❌ Rejects h2c over TLS         │
└──────────────────────────────────┘
```

## Pre-requisites

- [Dapr and Dapr CLI](https://docs.dapr.io/getting-started/install-dapr-cli/).
- Java JDK 17 (or greater)
- [Apache Maven](https://maven.apache.org/install.html) version 3.x.

## Setup and Run

1. Install dependencies:

```bash
cd ./checkout
mvn clean install
cd ..
```

2. Run the checkout app with Dapr:

```bash
dapr run -f .
```

## Expected Output

The application will print detailed header information showing:

1. **Outgoing Request Headers**: Headers sent from Java HttpClient to Dapr sidecar
2. **Response Headers**: Headers received back from the HTTPEndpoint
3. **Error Messages**: If the HTTPS endpoint rejects the hop-by-hop headers

Look for headers like:
- `Upgrade: h2c`
- `Connection: Upgrade`
- `HTTP2-Settings: AAMAAABkAAQAAP_`

## Stop

```bash
dapr stop -f .
```

## Files

- `resources/http-endpoint.yaml` - HTTPEndpoint resource configuration
- `checkout/src/main/java/com/service/CheckoutServiceApplication.java` - Modified to invoke HTTPEndpoint and log headers
- `dapr.yaml` - Multi-app run configuration

## Additional Links

- [Dapr HTTPEndpoint Documentation](https://docs.dapr.io/developing-applications/building-blocks/service-invocation/howto-invoke-non-dapr-endpoints/)
- [RFC 7230 - Hop-by-hop Headers](https://datatracker.ietf.org/doc/html/rfc7230#section-6.1)
- [RFC 7540 - HTTP/2 h2c Restrictions](https://datatracker.ietf.org/doc/html/rfc7540#section-3.2)
