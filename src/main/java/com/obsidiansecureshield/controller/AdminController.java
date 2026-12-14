package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.domain.Role;
import com.obsidiansecureshield.dto.AuditEntry;
import com.obsidiansecureshield.service.AuditService;
import com.obsidiansecureshield.service.MemberService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final AuditService auditService;
    private final MemberService memberService;

    public AdminController(AuditService auditService, MemberService memberService) {
        this.auditService = auditService;
        this.memberService = memberService;
    }

    @GetMapping("/audit")
    public List<AuditEntry> audit(@RequestParam(defaultValue = "50") int limit) {
        return auditService.recent(Math.min(limit, 200));
    }

    @PutMapping("/members/{username}/role")
    public Map<String, String> changeRole(@PathVariable String username, @RequestParam Role role) {
        memberService.assignRole(username, role);
        return Map.of("username", username, "role", role.name());
    }

    /**
     * Demo helper that shows which hardening flags are active at runtime.
     * Actuator stays restricted: health and info are public, metrics and
     * Prometheus need ADMIN, and every other endpoint is closed.
     */
    @GetMapping("/security-posture")
    public Map<String, Object> securityPosture() {
        return Map.of(
            "jwt", "HS256 (demo) - use RS256 + JWKS for Keycloak/Auth0",
            "mfa", "TOTP RFC 6238",
            "rateLimit", "fixed window per API key / IP, counter in the shared store",
            "piiEncryption", "AES-256-GCM at rest",
            "passwordHashing", "BCrypt cost 12",
            "csrf", "cookie/session flow only",
            "actuatorExposure", "health,info,prometheus,metrics");
    }
}
