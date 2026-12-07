/**
 * Trách nhiệm file: Gửi email OTP đặt lại mật khẩu qua SMTP khi được cấu hình, hoặc ghi log an toàn ở môi trường dev.
 */

package com.splitdebt.api.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailService {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    @Value("${app.mail.from:no-reply@splitdebt.local}")
    private String fromAddress;

    @Value("${spring.mail.host:}")
    private String mailHost;

    public boolean sendPasswordResetOtp(String toEmail, String fullName, String otp) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null || mailHost == null || mailHost.isBlank()) {
            log.info("SMTP chưa cấu hình (MAIL_HOST trống). Mã OTP đặt lại mật khẩu cho {} là: {}", toEmail, otp);
            return false;
        }

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(toEmail);
            message.setSubject("[SplitDebt] Mã OTP đặt lại mật khẩu");
            message.setText(
                    "Xin chào " + (fullName != null && !fullName.isBlank() ? fullName : "bạn") + ",\n\n"
                            + "Mã OTP đặt lại mật khẩu SplitDebt của bạn là: " + otp + "\n"
                            + "Mã có hiệu lực trong 15 phút. Nếu bạn không yêu cầu thao tác này, vui lòng bỏ qua email này.\n\n"
                            + "Trân trọng,\nĐội ngũ SplitDebt"
            );
            mailSender.send(message);
            return true;
        } catch (Exception ex) {
            log.warn("Không gửi được email OTP tới {}: {}", toEmail, ex.getMessage());
            return false;
        }
    }
}

