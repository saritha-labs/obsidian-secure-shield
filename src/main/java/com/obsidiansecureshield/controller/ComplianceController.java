package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.dto.ConsentRequest;
import com.obsidiansecureshield.dto.GdprExportResponse;
import com.obsidiansecureshield.service.MemberService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * GDPR / CCPA features for the signed-in subject: access export, consent flags
 * and right to erasure. Every route acts on the token subject only — there is no
 * username parameter to tamper with (BOLA defence).
 */
@RestController
@RequestMapping("/api/v1/compliance/me")
public class ComplianceController {

    private final MemberService memberService;

    public ComplianceController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping("/export")
    public GdprExportResponse export(Authentication authentication) {
        return memberService.export(authentication.getName());
    }

    @PutMapping("/consent")
    public Map<String, String> consent(Authentication authentication,
                                       @RequestBody ConsentRequest request) {
        memberService.recordConsent(authentication.getName(), request);
        return Map.of("status", "consent updated",
            "marketing", String.valueOf(request.marketing()),
            "analytics", String.valueOf(request.analytics()));
    }

    @DeleteMapping
    public ResponseEntity<Map<String, String>> erase(Authentication authentication) {
        memberService.erase(authentication.getName());
        return ResponseEntity.ok(Map.of("status", "erasure completed"));
    }
}
