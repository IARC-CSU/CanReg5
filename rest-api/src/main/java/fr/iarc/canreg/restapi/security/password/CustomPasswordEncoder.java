package fr.iarc.canreg.restapi.security.password;

import canreg.common.PasswordService;
import canreg.exceptions.SystemUnavailableException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.apache.commons.lang.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Custom password encoder using CanReg5's SHA-256 hashing with constant-time comparison.
 * Legacy unsalted SHA-1 hashes are intentionally rejected for API authentication.
 */
public class CustomPasswordEncoder implements PasswordEncoder {
    private static final Logger LOGGER = LoggerFactory.getLogger(CustomPasswordEncoder.class);
    private static final String ALGORITHM = "SHA-256";

    @Override
    public String encode(CharSequence plainTextPassword) {
        if (plainTextPassword == null) {
            throw new IllegalArgumentException("Password must not be null");
        }
        try {
            return PasswordService.getInstance().encrypt(String.valueOf(plainTextPassword), ALGORITHM);
        } catch (SystemUnavailableException e) {
            throw new IllegalStateException("Password hashing algorithm unavailable: " + ALGORITHM, e);
        }
    }

    @Override
    public boolean matches(CharSequence plainTextPassword, String passwordInDatabase) {
        if (plainTextPassword == null
                || plainTextPassword.length() == 0
                || StringUtils.isBlank(passwordInDatabase)) {
            return false;
        }
        try {
            String computed = PasswordService.getInstance().encrypt(String.valueOf(plainTextPassword), ALGORITHM);
            return MessageDigest.isEqual(
                    passwordInDatabase.getBytes(StandardCharsets.UTF_8),
                    computed.getBytes(StandardCharsets.UTF_8));
        } catch (SystemUnavailableException e) {
            LOGGER.error("Exception while encoding password", e);
            return false;
        }
    }
}
