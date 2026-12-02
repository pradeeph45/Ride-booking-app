package com.ridebooking.auth.application.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the first admin is created. There is deliberately no sign-up or API route that makes an admin (that would be
 * privilege escalation). Instead the operator names an account that already exists, in configuration they control.
 */
@ConfigurationProperties("ridebooking.auth.admin")
public record AdminBootstrapProperties(
        /* email of an EXISTING, email-verified account to promote to ADMIN at startup. Empty (the default) = do nothing */
        @DefaultValue("") String bootstrapEmail) {
}
