package com.ticketing.config;

import com.ticketing.entity.Role;
import com.ticketing.entity.User;
import com.ticketing.repository.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class DataSeeder implements CommandLineRunner {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public DataSeeder(UserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        createUser("admin@ticketing.local", "Admin123!", Role.ADMIN);
        createUser("organizer1@ticketing.local", "Organizer123!", Role.ORGANIZER);
        createUser("organizer2@ticketing.local", "Organizer123!", Role.ORGANIZER);
        createUser("customer1@ticketing.local", "Customer123!", Role.CUSTOMER);
        createUser("customer2@ticketing.local", "Customer123!", Role.CUSTOMER);
    }

    private void createUser(String email, String password, Role role) {
        if (!users.existsByEmail(email)) {
            users.save(new User(email, passwordEncoder.encode(password), role));
        }
    }
}
