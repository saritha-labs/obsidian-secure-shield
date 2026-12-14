package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.dto.MemberProfileResponse;
import com.obsidiansecureshield.service.MemberService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * v2 of the profile endpoint. v1 stays served but carries Deprecation/Sunset
 * headers (see ApiVersionHeaderFilter). New clients use this path.
 */
@RestController
@RequestMapping("/api/v2")
public class MemberControllerV2 {

    private final MemberService memberService;

    public MemberControllerV2(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping("/members/me")
    public MemberProfileResponse me(Authentication authentication) {
        return memberService.profile(authentication.getName());
    }
}
