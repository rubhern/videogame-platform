package com.videogameplatform.ratings.adapter.email;

import com.videogameplatform.ratings.application.reviews.ReviewNotices.Mailer;
import com.videogameplatform.ratings.application.reviews.ReviewNotices.Waiting;
import jakarta.mail.MessagingException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/** Plain-text notice to the owner's inbox. It holds game titles and counts, never a review. */
public final class SmtpReviewNotice implements Mailer {
    private static final Logger LOGGER = LoggerFactory.getLogger(SmtpReviewNotice.class);

    private final JavaMailSender mail;
    private final String from;
    private final String inbox;
    private final String panel;

    public SmtpReviewNotice(JavaMailSender mail, String from, String inbox, String origin) {
        this.mail = mail;
        this.from = from;
        this.inbox = inbox;
        this.panel = origin + "/administracion/catalogo?tab=resenas";
    }

    @Override
    public boolean send(Waiting waiting) {
        try {
            var message = mail.createMimeMessage();
            var helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(inbox);
            helper.setSubject("Gameómetro · Reseñas por revisar");
            helper.setText(text(waiting));
            mail.send(message);
            return true;
        } catch (MailException | MessagingException exception) {
            // Exception messages may contain addresses or SMTP commands: only the type is logged.
            LOGGER.warn(
                    "Review notice could not be sent: cause={}",
                    exception.getClass().getSimpleName());
            return false;
        }
    }

    private String text(Waiting waiting) {
        return "Reseñas que esperan aprobación: "
                + waiting.pending()
                + "\nReseñas con denuncias abiertas: "
                + waiting.reported()
                + "\n\nJuegos:\n"
                + waiting.titles().stream()
                        .map(title -> "- " + title)
                        .collect(Collectors.joining("\n"))
                + "\n\nRevísalas en el panel:\n"
                + panel
                + "\n";
    }
}
