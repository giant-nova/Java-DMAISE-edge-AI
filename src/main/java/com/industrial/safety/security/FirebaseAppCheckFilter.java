package com.industrial.safety.security;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Firebase App Check filter for Android device integrity verification.
 *
 * <p>Inspects the {@code X-Firebase-AppCheck} header on API requests originating
 * from the Android mobile command center. This header carries an App Check token
 * issued by the Firebase SDK after verifying device integrity via:
 * <ul>
 *   <li>Play Integrity API (production)</li>
 *   <li>Debug provider (CI/CD only)</li>
 * </ul>
 *
 * <p>When {@code app.firebase.app-check.enabled=true}, requests missing or carrying
 * an invalid App Check token are rejected with {@code 403 Forbidden} before they
 * reach the business logic layer. This prevents API abuse from non-genuine devices
 * (emulators running bots, repackaged APKs, etc.).
 *
 * <p>App Check is distinct from authentication – it verifies the <em>app</em>,
 * not the <em>user</em>. Both checks must pass: App Check (device integrity) and
 * JWT (user identity).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FirebaseAppCheckFilter extends OncePerRequestFilter {

    @Value("${app.firebase.app-check.enabled:true}")
    private boolean appCheckEnabled;

    private static final String APP_CHECK_HEADER = "X-Firebase-AppCheck";

    // Paths that are exempted from App Check (e.g., WebSocket handshake, health probe)
    private static final String[] EXEMPT_PATHS = {
        "/actuator/health",
        "/actuator/prometheus",
        "/ws-telemetry",
        "/api/v1/auth"
    };

    @Override
    protected void doFilterInternal(
        @NonNull HttpServletRequest  request,
        @NonNull HttpServletResponse response,
        @NonNull FilterChain         filterChain
    ) throws ServletException, IOException {

        if (!appCheckEnabled || isExemptPath(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        String appCheckToken = request.getHeader(APP_CHECK_HEADER);

        if (!StringUtils.hasText(appCheckToken)) {
            log.warn("App Check token missing | path={} remoteAddr={}",
                request.getRequestURI(), request.getRemoteAddr());
            sendForbidden(response, "Missing X-Firebase-AppCheck token");
            return;
        }

        try {
            // Verify the App Check token using Firebase Admin SDK
            FirebaseToken decoded = FirebaseAuth.getInstance().verifySessionCookie(appCheckToken);
            log.debug("App Check verified | uid={} path={}", decoded.getUid(), request.getRequestURI());
            filterChain.doFilter(request, response);

        } catch (Exception ex) {
            log.warn("App Check verification failed | path={} error={}",
                request.getRequestURI(), ex.getMessage());
            sendForbidden(response, "Invalid Firebase App Check token");
        }
    }

    private boolean isExemptPath(HttpServletRequest request) {
        String path = request.getRequestURI();
        for (String exempt : EXEMPT_PATHS) {
            if (path.startsWith(exempt)) return true;
        }
        return false;
    }

    private void sendForbidden(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType("application/json");
        response.getWriter().write(
            String.format("{\"error\": \"FORBIDDEN\", \"message\": \"%s\"}", message)
        );
    }
}
