package com.obsidiansecureshield.payment;

/**
 * @param reference     provider side id for this charge or refund
 * @param status        provider outcome
 * @param nextActionUrl 3-D Secure challenge URL when the status needs an action
 * @param declineCode   safe, non-sensitive reason code for a decline
 */
public record ProviderResult(String reference, ProviderStatus status, String nextActionUrl, String declineCode) {

    public static ProviderResult captured(String reference) {
        return new ProviderResult(reference, ProviderStatus.CAPTURED, null, null);
    }

    public static ProviderResult failed(String code) {
        return new ProviderResult(null, ProviderStatus.FAILED, null, code);
    }
}
