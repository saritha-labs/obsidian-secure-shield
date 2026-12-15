package com.obsidiansecureshield.exception

import org.slf4j.MDC
import org.springframework.http.HttpStatus
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.access.AccessDeniedException
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.servlet.resource.NoResourceFoundException
import spock.lang.Specification

class GlobalExceptionHandlerSpec extends Specification {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler()

    private static MockHttpServletRequest request() {
        def req = new MockHttpServletRequest()
        req.setRequestURI("/api/v1/members/me")
        req
    }

    def cleanup() {
        MDC.clear()
    }

    def "an ApiException keeps its status and message"() {
        when:
        def response = handler.handleApi(new ApiException(HttpStatus.CONFLICT, "Already exists"), request())

        then:
        response.statusCode == HttpStatus.CONFLICT
        response.body.status == 409
        response.body.title == "Conflict"
        response.body.detail == "Already exists"
        response.body.path == "/api/v1/members/me"
    }

    def "the correlation id is copied into the problem body"() {
        given:
        MDC.put("correlationId", "corr-12345678")

        when:
        def response = handler.handleApi(new ApiException(HttpStatus.UNAUTHORIZED, "No"), request())

        then:
        response.body.correlationId == "corr-12345678"
        response.body.timestamp != null
        response.body.type == "about:blank"
    }

    def "bean validation errors become a field map"() {
        given:
        def binding = new BeanPropertyBindingResult(new Object(), "request")
        binding.addError(new FieldError("request", "username", "must not be blank"))
        def ex = new MethodArgumentNotValidException(null, binding)

        when:
        def response = handler.handleValidation(ex, request())

        then:
        response.statusCode == HttpStatus.BAD_REQUEST
        response.body.fieldErrors == [username: "must not be blank"]
    }

    def "validation with no field errors omits the field map"() {
        given:
        def binding = new BeanPropertyBindingResult(new Object(), "request")
        def ex = new MethodArgumentNotValidException(null, binding)

        when:
        def response = handler.handleValidation(ex, request())

        then:
        response.statusCode == HttpStatus.BAD_REQUEST
        !response.body.containsKey("fieldErrors")
    }

    def "malformed JSON is a 400"() {
        when:
        def response = handler.handleUnreadable(request())

        then:
        response.statusCode == HttpStatus.BAD_REQUEST
        response.body.detail == "Malformed JSON request body"
    }

    def "access denied is a 403 without internal detail"() {
        when:
        def response = handler.handleDenied(request())

        then:
        response.statusCode == HttpStatus.FORBIDDEN
        response.body.detail == "You do not have permission for this action"
    }

    def "a missing resource is a 404"() {
        when:
        def response = handler.handleNoResource(request())

        then:
        response.statusCode == HttpStatus.NOT_FOUND
    }

    def "a domain IllegalArgumentException is a 400"() {
        when:
        def response = handler.handleIllegalArgument(new IllegalArgumentException("bad phone"), request())

        then:
        response.statusCode == HttpStatus.BAD_REQUEST
        response.body.detail == "bad phone"
    }

    def "a domain IllegalStateException is a 409"() {
        when:
        def response = handler.handleIllegalState(new IllegalStateException("copy on loan"), request())

        then:
        response.statusCode == HttpStatus.CONFLICT
        response.body.detail == "copy on loan"
    }

    def "an unexpected exception is a 500 with no internals"() {
        when:
        def response = handler.handleUnexpected(new RuntimeException("SQL: select * from members"), request())

        then:
        response.statusCode == HttpStatus.INTERNAL_SERVER_ERROR
        !response.body.detail.contains("select")
        response.body.detail.contains("correlation id")
        response.body.path == "/api/v1/members/me"
    }

    def "an unreadable body keeps the request path"() {
        when:
        def ex = new HttpMessageNotReadableException("bad json", (Throwable) null)
        def response = handler.handleUnreadable(request())

        then:
        ex != null
        response.body.path == "/api/v1/members/me"
        response.body.status == 400
    }
}
