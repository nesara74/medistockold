package com.medistock;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
@Configuration
class Bootstrap {
 @Bean CommandLineRunner seed(UserRepository users, PasswordEncoder encoder) {
  return args -> { if(users.findByUsername("admin@medistock.local").isEmpty()){
   AppUser a=new AppUser(); a.username="admin@medistock.local"; a.password=encoder.encode("ChangeMe123!"); a.fullName="Platform Administrator"; a.role="SUPER_ADMIN"; users.save(a);
  }};
 }
}
