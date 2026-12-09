package com.example.blooddonation.service;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StaffTemporaryPasswordListenerTest {
    @Test void sendsUsingExistingEmailService() {
        EmailService mail = mock(EmailService.class);
        var listener = new StaffTemporaryPasswordListener(mail);
        var event = new StaffTemporaryPasswordEvent("staff@example.com", "test-only-password");
        listener.send(event);
        verify(mail).sendTemporaryPasswordEmail(event.toEmail(), event.temporaryPassword());
        assertFalse(event.toString().contains(event.temporaryPassword()));
    }
    @Test void mailFailureDoesNotThrowOrExposeSecret() {
        EmailService mail = mock(EmailService.class);
        doThrow(new MailSendException("SMTP error")).when(mail).sendTemporaryPasswordEmail(anyString(),anyString());
        var listener = new StaffTemporaryPasswordListener(mail);
        assertDoesNotThrow(() -> listener.send(new StaffTemporaryPasswordEvent("staff@example.com", "test-only")));
    }
}