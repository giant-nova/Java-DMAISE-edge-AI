package com.industrial.safety.security;

import com.industrial.safety.model.dto.TelemetryEventDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * STOMP inbound channel interceptor for WebSocket JWT authentication.
 *
 * <p>Intercepts every STOMP frame on the inbound channel. On {@code CONNECT},
 * it extracts the JWT from the {@code Authorization} header and validates it.
 * A valid token attaches a {@link UsernamePasswordAuthenticationToken} to the
 * STOMP session, which Spring Security then propagates to all subsequent frames
 * (SUBSCRIBE, SEND) from the same session.
 *
 * <p>This approach follows the Spring WebSocket security model where:
 * <ul>
 *   <li>HTTP-level security protects the WebSocket handshake endpoint.</li>
 *   <li>STOMP-level interceptors authenticate individual sessions.</li>
 * </ul>
 *
 * <p>If the token is missing or invalid during CONNECT, an exception is thrown
 * which causes Spring to close the WebSocket connection with a STOMP ERROR frame.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtChannelInterceptor implements ChannelInterceptor {

    private final JwtTokenProvider jwtTokenProvider;

    private static final String BEARER_PREFIX = "Bearer ";

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
            MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

        if (accessor == null) return message;

        // Only authenticate on CONNECT frames (JWT is validated once per session)
        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            String authHeader = accessor.getFirstNativeHeader("Authorization");

            if (!StringUtils.hasText(authHeader) || !authHeader.startsWith(BEARER_PREFIX)) {
                throw new IllegalArgumentException(
                    "STOMP CONNECT rejected: Missing or malformed Authorization header");
            }

            String token = authHeader.substring(BEARER_PREFIX.length());

            if (!jwtTokenProvider.isValid(token)) {
                throw new IllegalArgumentException(
                    "STOMP CONNECT rejected: Invalid or expired JWT");
            }

            String subject = jwtTokenProvider.extractSubject(token);
            UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                    subject,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))
                );

            accessor.setUser(authentication);
            SecurityContextHolder.getContext().setAuthentication(authentication);

            log.info("WebSocket STOMP session authenticated | user={}", subject);
        }

        return message;
    }
}
