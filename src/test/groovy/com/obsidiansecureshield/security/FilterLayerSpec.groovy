package com.obsidiansecureshield.security

import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import spock.lang.Specification

/**
 * Unit tests for the servlet security filters. Each filter is driven with mock
 * request/response objects, without starting a Spring context.
 */
class FilterLayerSpec extends Specification {

    def cleanup() {
        SecurityContextHolder.clearContext()
    }

    private static MockHttpServletRequest request(String method, String uri) {
        new MockHttpServletRequest(method, uri)
    }

    def "correlation id from the client is reused when it is safe"() {
        given:
        def filter = new CorrelationIdFilter()
        def req = request("GET", "/api/v1/members/me")
        req.addHeader(CorrelationIdFilter.HEADER, "corr-12345678")
        def res = new MockHttpServletResponse()
        def chain = new MockFilterChain()

        when:
        filter.doFilter(req, res, chain)

        then:
        res.getHeader(CorrelationIdFilter.HEADER) == "corr-12345678"
        chain.request != null
    }

    def "an unsafe correlation id is replaced and the MDC is cleared"() {
        given:
        def filter = new CorrelationIdFilter()
        def req = request("GET", "/api/v1/members/me")
        req.addHeader(CorrelationIdFilter.HEADER, "bad id with spaces")
        def res = new MockHttpServletResponse()

        when:
        filter.doFilter(req, res, new MockFilterChain())

        then:
        res.getHeader(CorrelationIdFilter.HEADER) != "bad id with spaces"
        res.getHeader(CorrelationIdFilter.HEADER).length() == 36
        org.slf4j.MDC.get("correlationId") == null
    }

    def "v1 responses are marked deprecated and v2 responses are not"() {
        given:
        def filter = new ApiVersionHeaderFilter()
        def v1 = new MockHttpServletResponse()
        def v2 = new MockHttpServletResponse()

        when:
        filter.doFilter(request("GET", "/api/v1/members/me"), v1, new MockFilterChain())
        filter.doFilter(request("GET", "/api/v2/members/me"), v2, new MockFilterChain())

        then:
        v1.getHeader("Deprecation") == "true"
        v1.getHeader("Sunset") != null
        v1.getHeader("X-API-Version") == "1"
        v1.getHeader("Link").contains("successor-version")

        and:
        v2.getHeader("X-API-Version") == "2"
        v2.getHeader("Deprecation") == null
    }

    def "oversized request bodies are rejected before the chain runs"() {
        given:
        def filter = new RequestSizeFilter(100)
        def req = request("POST", "/api/v1/members")
        req.setContent(new byte[200])
        def res = new MockHttpServletResponse()
        def chain = new MockFilterChain()

        when:
        filter.doFilter(req, res, chain)

        then:
        res.status == 413
        chain.request == null
    }

    def "small request bodies pass the size filter"() {
        given:
        def filter = new RequestSizeFilter(1000)
        def req = request("POST", "/api/v1/members")
        req.setContent(new byte[10])
        def chain = new MockFilterChain()

        when:
        filter.doFilter(req, new MockHttpServletResponse(), chain)

        then:
        chain.request != null
    }

    def "an API key sets a SERVICE authentication"() {
        given:
        def filter = new ApiKeyAuthenticationFilter("svc-key:clientA")
        def req = request("GET", "/api/v1/service/ping")
        req.addHeader("X-API-Key", "svc-key")

        when:
        filter.doFilter(req, new MockHttpServletResponse(), new MockFilterChain())

        then:
        SecurityContextHolder.context.authentication.name == "service:clientA"
        SecurityContextHolder.context.authentication.authorities*.authority == ["ROLE_SERVICE"]
    }

    def "an invalid API key is rejected with 401"() {
        given:
        def filter = new ApiKeyAuthenticationFilter("svc-key:clientA")
        def req = request("GET", "/api/v1/service/ping")
        req.addHeader("X-API-Key", "wrong-key")
        def res = new MockHttpServletResponse()
        def chain = new MockFilterChain()

        when:
        filter.doFilter(req, res, chain)

        then:
        res.status == 401
        res.contentAsString.contains("Invalid API key")
        chain.request == null
    }

    def "a request without an API key continues unauthenticated"() {
        given:
        def filter = new ApiKeyAuthenticationFilter("svc-key:clientA")
        def chain = new MockFilterChain()

        when:
        filter.doFilter(request("GET", "/api/v1/members/me"), new MockHttpServletResponse(), chain)

        then:
        chain.request != null
        SecurityContextHolder.context.authentication == null
    }

    def "a blank API key continues unauthenticated"() {
        given:
        def filter = new ApiKeyAuthenticationFilter("svc-key:clientA")
        def req = request("GET", "/api/v1/members/me")
        req.addHeader("X-API-Key", "   ")
        def chain = new MockFilterChain()

        when:
        filter.doFilter(req, new MockHttpServletResponse(), chain)

        then:
        chain.request != null
        SecurityContextHolder.context.authentication == null
    }

    def "an API key filter ignores malformed entries"() {
        given:
        def filter = new ApiKeyAuthenticationFilter("svc-key:clientA, :blank, no-colon")

        when:
        filter.doFilter(request("GET", "/api/v1/service/ping"), new MockHttpServletResponse(), new MockFilterChain())

        then:
        SecurityContextHolder.context.authentication == null
    }

    def "an empty API key configuration rejects every key"() {
        given:
        def filter = new ApiKeyAuthenticationFilter("")
        def req = request("GET", "/api/v1/service/ping")
        req.addHeader("X-API-Key", "anything")
        def res = new MockHttpServletResponse()
        def chain = new MockFilterChain()

        when:
        filter.doFilter(req, res, chain)

        then:
        res.status == 401
        chain.request == null
    }

    def "an idempotency key is accepted once and rejected on replay"() {
        given:
        def filter = new IdempotencyFilter(10)
        def req = request("POST", "/api/v1/loans/checkout")
        req.addHeader("Idempotency-Key", "key-1")
        def first = new MockHttpServletResponse()
        def second = new MockHttpServletResponse()

        when:
        filter.doFilter(req, first, new MockFilterChain())

        then:
        first.status == 200

        when:
        filter.doFilter(req, second, new MockFilterChain())

        then:
        second.status == 409
        second.contentAsString.contains("already used")
    }

    def "a blank idempotency key is rejected with 400"() {
        given:
        def filter = new IdempotencyFilter(10)
        def req = request("POST", "/api/v1/loans/checkout")
        req.addHeader("Idempotency-Key", " ")
        def res = new MockHttpServletResponse()

        when:
        filter.doFilter(req, res, new MockFilterChain())

        then:
        res.status == 400
    }

    def "an over-long idempotency key is rejected with 400"() {
        given:
        def filter = new IdempotencyFilter(10)
        def req = request("POST", "/api/v1/loans/checkout")
        req.addHeader("Idempotency-Key", "x" * 101)
        def res = new MockHttpServletResponse()

        when:
        filter.doFilter(req, res, new MockFilterChain())

        then:
        res.status == 400
    }

    def "idempotency filter skips non-API and payments paths"() {
        given:
        def filter = new IdempotencyFilter(10)
        def chain1 = new MockFilterChain()
        def chain2 = new MockFilterChain()
        def chain3 = new MockFilterChain()

        when:
        filter.doFilter(request("GET", "/api/v1/loans/checkout"), new MockHttpServletResponse(), chain1)
        def req2 = request("POST", "/other/path")
        req2.addHeader("Idempotency-Key", "k")
        filter.doFilter(req2, new MockHttpServletResponse(), chain2)
        def req3 = request("POST", "/api/v1/payments/charge")
        req3.addHeader("Idempotency-Key", "k")
        filter.doFilter(req3, new MockHttpServletResponse(), chain3)

        then:
        chain1.request != null
        chain2.request != null
        chain3.request != null
    }

    def "the rate limiter returns 429 after the bucket is empty"() {
        given:
        def filter = new RateLimitFilter(1, 0)
        def req = request("GET", "/api/v1/members/me")
        def first = new MockHttpServletResponse()
        def second = new MockHttpServletResponse()

        when:
        filter.doFilter(req, first, new MockFilterChain())

        then:
        first.status == 200
        first.getHeader("X-RateLimit-Remaining") == "0"

        when:
        filter.doFilter(req, second, new MockFilterChain())

        then:
        second.status == 429
        second.getHeader("Retry-After") == "1"
    }

    def "non-API routes skip the rate limiter"() {
        given:
        def filter = new RateLimitFilter(0, 0)
        def chain = new MockFilterChain()

        when:
        filter.doFilter(request("GET", "/actuator/health"), new MockHttpServletResponse(), chain)

        then:
        chain.request != null
    }

    def "client key prefers the API key, then the forwarded IP, then the remote address"() {
        given:
        def apiKeyReq = request("GET", "/api/v1/x")
        apiKeyReq.addHeader("X-API-Key", "abc")
        def forwardedReq = request("GET", "/api/v1/x")
        forwardedReq.addHeader("X-Forwarded-For", "10.0.0.1, 10.0.0.2")
        def remoteReq = request("GET", "/api/v1/x")
        remoteReq.remoteAddr = "192.168.0.9"

        expect:
        FilterSupport.clientKey(apiKeyReq).startsWith("api-key:")
        FilterSupport.clientKey(forwardedReq) == "ip:10.0.0.1"
        FilterSupport.clientKey(remoteReq) == "ip:192.168.0.9"
    }

    def "writeProblem returns RFC 7807 JSON with the correlation id"() {
        given:
        def req = request("GET", "/api/v1/x")
        def res = new MockHttpServletResponse()
        res.addHeader(CorrelationIdFilter.HEADER, "corr-12345678")

        when:
        FilterSupport.writeProblem(req, res, 403, "Forbidden", "no \"access\"")

        then:
        res.status == 403
        res.contentType.startsWith("application/problem+json")
        res.contentAsString.contains("\"status\":403")
        res.contentAsString.contains("\"path\":\"/api/v1/x\"")
        res.contentAsString.contains("corr-12345678")
        res.contentAsString.contains("no \\\"access\\\"")
    }

    def "writeProblem handles missing correlation id and trace id"() {
        given:
        def req = request("GET", "/api/v1/y")
        def res = new MockHttpServletResponse()

        when:
        FilterSupport.writeProblem(req, res, 400, "Bad", "line1\nline2\r")

        then:
        res.status == 400
        res.contentAsString.contains("\"correlationId\":\"\"")
        res.contentAsString.contains("\"traceId\":\"\"")
    }

    def "clientKey falls back to remote address when no api key or forwarded"() {
        given:
        def req = request("GET", "/api/v1/x")
        req.remoteAddr = "10.1.2.3"
        expect:
        FilterSupport.clientKey(req) == "ip:10.1.2.3"
    }

    def "clientKey treats a blank api key as absent"() {
        given:
        def req = request("GET", "/api/v1/x")
        req.addHeader("X-API-Key", "   ")
        req.remoteAddr = "10.1.2.3"
        expect:
        FilterSupport.clientKey(req) == "ip:10.1.2.3"
    }

    def "clientKey treats a blank forwarded header as absent"() {
        given:
        def req = request("GET", "/api/v1/x")
        req.addHeader("X-Forwarded-For", "   ")
        req.remoteAddr = "10.1.2.3"
        expect:
        FilterSupport.clientKey(req) == "ip:10.1.2.3"
    }

    def "escape returns empty for null"() {
        expect:
        FilterSupport.escape(null) == ""
    }
}
