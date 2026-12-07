package com.videogameplatform.catalogue.adapter.email;

import com.videogameplatform.catalogue.application.wishlist.WishlistEmail;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Delivery;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Game;
import jakarta.mail.MessagingException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

/** Spanish launch notice with the Gameómetro mail palette and a plain-text alternative. */
public final class SmtpWishlistEmail implements WishlistEmail.Mailer {
    private final JavaMailSender mail;
    private final String origin;
    private final String from;

    public SmtpWishlistEmail(JavaMailSender mail, String origin, String from) {
        this.mail = mail;
        this.origin = origin;
        this.from = from;
    }

    @Override
    public boolean send(String recipient, Delivery delivery) {
        String browser = origin + "/baja-avisos#" + delivery.capability();
        String machine =
                origin
                        + "/api/v1/notifications/wishlist-email/unsubscribe?token="
                        + delivery.capability();
        String subject =
                delivery.games().size() == 1
                        ? "Hoy sale un juego de tus deseados"
                        : "Hoy salen juegos de tus deseados";
        StringBuilder text = new StringBuilder(subject).append("\n\n");
        StringBuilder html =
                new StringBuilder(
                                """
                <html lang="es"><body style="margin:0;background:#0b0e18;color:#f5f7ff;font-family:Arial,sans-serif">
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0"><tr><td align="center">
                <table role="presentation" width="100%" cellpadding="24" style="max-width:560px;background:#121827;border-top:3px solid #9db3ff">
                <tr><td><strong>Gameómetro</strong><h1 style="font-size:24px;color:#f5f7ff">
                """)
                        .append(subject)
                        .append("</h1><ul style=\"padding-left:20px\">");
        for (Game game : delivery.games()) {
            String url =
                    UriComponentsBuilder.fromUri(URI.create(origin))
                            .pathSegment("games", game.gameId(), game.slug())
                            .build()
                            .encode()
                            .toUriString();
            text.append(game.title()).append("\n").append(url).append("\n\n");
            html.append("<li style=\"margin-bottom:14px\"><a style=\"color:#ffb35c\" href=\"")
                    .append(HtmlUtils.htmlEscape(url))
                    .append("\">")
                    .append(HtmlUtils.htmlEscape(game.title()))
                    .append("</a></li>");
        }
        html.append("</ul>");
        if (delivery.more()) {
            text.append("Ver más en Mis deseados: ").append(origin).append("/mis-deseados\n\n");
            html.append("<p><a style=\"color:#ffb35c\" href=\"")
                    .append(origin)
                    .append("/mis-deseados\">Ver más en Mis deseados</a></p>");
        }
        text.append("Gameómetro\nDejar de recibir estos avisos: ").append(browser);
        html.append(
                        "<p style=\"border-top:1px solid #4b5370;padding-top:16px\"><a style=\"color:#bbcbff\" href=\"")
                .append(browser)
                .append(
                        "\">Dejar de recibir estos avisos</a></p></td></tr></table></td></tr></table></body></html>");
        try {
            var message = mail.createMimeMessage();
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setValidateAddresses(true);
            helper.setTo(recipient);
            helper.setSubject("Gameómetro · " + subject);
            helper.setText(text.toString(), html.toString());
            message.setHeader("List-Unsubscribe", "<" + machine + ">");
            message.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
            message.setHeader("X-Mailjet-TrackOpen", "0");
            message.setHeader("X-Mailjet-TrackClick", "0");
            mail.send(message);
            return true;
        } catch (MailException | MessagingException exception) {
            // Neither the exception nor the SMTP command can be exported: they may hold the
            // recipient or withdrawal capability. The running job counts the generic outcome.
            return false;
        }
    }
}
