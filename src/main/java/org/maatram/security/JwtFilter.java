package org.maatram.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.List;

@Component
public class JwtFilter extends OncePerRequestFilter {
    /** What somebody who only joined a practice run can do: answer, confirm, check in, and clear their messages. */
    private static final java.util.regex.Pattern GUEST_MAY = java.util.regex.Pattern.compile("/api/(student/(events/\\d+/(respond|confirm|report|said-there)|check-in|practice)|notifications/(\\d+/read|read-all))");
    private final JwtService jwtService;
    private final UserRepository users;
    public JwtFilter(JwtService jwtService, UserRepository users) { this.jwtService=jwtService; this.users=users; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            Long uid = null; java.time.Instant issued = null;
            try { var token = jwtService.verify(header.substring(7)); uid = token.getClaim("uid").asLong(); issued = token.getIssuedAtAsInstant(); }
            catch (Exception ignored) { /* Invalid tokens are unauthenticated; protected endpoints remain denied. */ }
            User user = null;
            if (uid != null) {
                try { user = users.findById(uid).orElse(null); }
                catch (RuntimeException dbNotReady) {      // the database is waking up: a good sign-in must not look like a bad one
                    response.setStatus(503); response.setContentType("application/json");
                    response.getWriter().write("{\"status\":503,\"message\":\"The server is waking up. Please try again in a moment.\"}");
                    return;
                }
            }
            // a new password ends every older sign-in (a lost phone, for example); sign-in times are kept in whole seconds
            if (user != null && user.getSignInsFrom() != null && (issued == null || issued.plusSeconds(1).isBefore(user.getSignInsFrom()))) user = null;
            if (user != null && user.getStaffStatus() == null) {          // disabled officials are signed out immediately
                UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                        user.getEmail(), null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                SecurityContextHolder.getContext().setAuthentication(auth);
                // demo accounts can look at everything but never change anything
                String m = request.getMethod();
                if (org.maatram.service.Who.guest(user) && !("GET".equals(m) || "HEAD".equals(m) || "OPTIONS".equals(m)) && !GUEST_MAY.matcher(request.getRequestURI()).matches()) {
                    response.setStatus(403); response.setContentType("application/json");
                    response.getWriter().write("{\"status\":403,\"message\":\"You are a guest of a practice run. Sign up to use the planner for real.\"}");
                    return;
                }
                if (org.maatram.service.DemoService.isDemo(user.getEmail()) && !("GET".equals(m) || "HEAD".equals(m) || "OPTIONS".equals(m))) {
                    response.setStatus(403); response.setContentType("application/json");
                    response.getWriter().write("{\"status\":403,\"message\":\"Demo mode: nothing is saved. Sign up to use the planner for real.\"}");
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }
}
