package com.example.blooddonation.service;

import com.example.blooddonation.service.impl.EmailServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    private static final String SENDER = "system@example.com";
    private static final String RECIPIENT = "staff@example.com";

    @Mock
    private JavaMailSender mailSender;

    @InjectMocks
    private EmailServiceImpl emailService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(emailService, "senderEmail", SENDER);
    }

    private SimpleMailMessage captureMessage() {
        ArgumentCaptor<SimpleMailMessage> captor =
                ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        SimpleMailMessage message = captor.getValue();
        assertEquals(SENDER, message.getFrom());
        assertArrayEquals(new String[]{RECIPIENT}, message.getTo());
        assertNotNull(message.getText());
        return message;
    }

    @Test
    void shouldSendVerificationOtpEmail() {
        emailService.sendOtpEmail(RECIPIENT, "012345");
        SimpleMailMessage message = captureMessage();
        assertEquals("BloodDonation - Mã xác minh email", message.getSubject());
        assertTrue(message.getText().contains("012345"));
        assertTrue(message.getText().contains("5 phút"));
    }

    @Test
    void shouldSendPasswordResetOtpEmail() {
        emailService.sendPasswordResetEmail(RECIPIENT, "654321");
        SimpleMailMessage message = captureMessage();
        assertEquals("BloodDonation - Đặt lại mật khẩu", message.getSubject());
        assertTrue(message.getText().contains("654321"));
        assertTrue(message.getText().contains("5 phút"));
    }

    @Test
    void shouldSendTemporaryPasswordEmail() {
        emailService.sendTemporaryPasswordEmail(RECIPIENT, "Temporary@123");
        SimpleMailMessage message = captureMessage();
        assertEquals("BloodDonation - Tài khoản nhân viên", message.getSubject());
        assertTrue(message.getText().contains("Temporary@123"));
        assertTrue(message.getText().contains(RECIPIENT));
        assertTrue(message.getText().contains("đổi mật khẩu"));
    }
}
