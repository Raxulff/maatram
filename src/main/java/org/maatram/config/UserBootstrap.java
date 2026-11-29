package org.maatram.config;

import org.maatram.model.Role;
import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.maatram.service.AuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import java.util.Arrays;

/** Creates the Office (main) account from configuration so the app always has someone who can add officials. */
@Component
public class UserBootstrap implements ApplicationRunner {
    private final UserRepository users;
    private final AuthService auth;
    private final String[] moderatorEmails;
    private final String officeEmail, officePassword;
    public UserBootstrap(UserRepository users, AuthService auth,
                         @Value("${maatram.bootstrap-moderators:}") String moderatorEmails,
                         @Value("${maatram.office.email:}") String officeEmail,
                         @Value("${maatram.office.password:}") String officePassword) {
        this.users=users; this.auth=auth;
        this.officeEmail=officeEmail.trim().toLowerCase(); this.officePassword=officePassword;
        this.moderatorEmails=Arrays.stream(moderatorEmails.split(","))
                .map(String::trim).filter(s->!s.isBlank()).toArray(String[]::new);
    }
    @Override
    public void run(ApplicationArguments args) {
        for (String email: moderatorEmails) {
            String normalized=email.toLowerCase();
            User user=users.findByEmail(normalized).orElseGet(() -> users.save(new User(normalized)));
            if (user.getRole()!=Role.MODERATOR) user.setRole(Role.MODERATOR);
            users.save(user);
        }
        if (!officeEmail.isBlank() && officePassword.length()>=8) {
            User user=users.findByEmail(officeEmail).orElseGet(() -> new User(officeEmail));
            user.setRole(Role.MODERATOR); user.setStaffStatus(null);
            if (user.getPasswordHash()==null) user.setPasswordHash(auth.hash(officePassword));
            users.save(user);
        }
    }
}
