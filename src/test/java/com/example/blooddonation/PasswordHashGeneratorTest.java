package com.example.blooddonation;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;

class PasswordHashGeneratorTest {

    @Test
    void shouldHashAndVerifyPassword() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String password = "Test-only@12345";
        String hash = encoder.encode(password);
        assertNotEquals(password, hash);
        assertTrue(encoder.matches(password, hash));
        assertFalse(encoder.matches("WrongPassword", hash));
    }

    @Test
    void shouldGenerateDifferentHashesForSamePassword() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String password = "Test-only@12345";
        String first = encoder.encode(password);
        String second = encoder.encode(password);
        assertNotEquals(first, second);
        assertTrue(encoder.matches(password, first));
        assertTrue(encoder.matches(password, second));
    }
}
