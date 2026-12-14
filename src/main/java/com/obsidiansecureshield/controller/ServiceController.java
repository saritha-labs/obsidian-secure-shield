package com.obsidiansecureshield.controller;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Service-to-service endpoint, reachable only with a valid X-API-Key
 * (ROLE_SERVICE). A human JWT gets 403 here.
 */
@RestController
@RequestMapping("/api/v1/service")
public class ServiceController {

    @GetMapping("/ping")
    public Map<String, String> ping(Authentication authentication) {
        return Map.of("status", "ok", "service", authentication.getName());
    }
}
