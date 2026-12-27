package com.demo.store;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The test users. They share one password, which comes from the environment and is never in the code. */
@Component
public class DemoUsers {

    private final List<String> users;
    private final String password;

    public DemoUsers(@Value("${demo.users}") List<String> users, @Value("${demo.password}") String password) {
        this.users = users.stream().map(DemoUsers::normalise).filter(u -> !u.isEmpty()).toList();
        this.password = password.trim();
        Logger logger = LoggerFactory.getLogger(DemoUsers.class);
        if (canSignIn()) {
            logger.info("Demo store ready at /app with {} test users", this.users.size());
        } else {
            logger.warn("DEMO_PASSWORD is not set, so nobody can sign in to /app. /normal and /error work as usual.");
        }
    }

    public boolean canSignIn() {
        return !password.isEmpty() && !users.isEmpty();
    }

    /** The user ID when the sign-in is right. The same ID goes to RUM and to the login records. */
    public Optional<String> signIn(String username, String attempt) {
        String user = normalise(username);
        boolean passwordMatches = MessageDigest.isEqual(
            password.getBytes(StandardCharsets.UTF_8), attempt.getBytes(StandardCharsets.UTF_8));
        return canSignIn() && passwordMatches && users.contains(user) ? Optional.of(user) : Optional.empty();
    }

    static String normalise(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
