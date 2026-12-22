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
    private final JwtService jwtService;
    private final UserRepository users;
    public JwtFilter(JwtService jwtService, UserRepository users) { this.jwtService=jwtService; this.users=users; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            Long uid = null;
            try { uid = jwtService.verify(header.substring(7)).getClaim("uid").asLong(); }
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
            if (user != null && user.getStaffStatus() == null) {          // disabled officials are signed out immediately
                UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                        user.getEmail(), null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                SecurityContextHolder.getContext().setAuthentication(auth);
                // demo accounts can look at everything but never change anything
                String m = request.getMethod();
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
