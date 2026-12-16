package com.medistock;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
@Configuration
class SecurityConfig {
 @Bean PasswordEncoder passwordEncoder(){ return new BCryptPasswordEncoder(); }
 @Bean SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
  return http.csrf(csrf->csrf.disable())
   .authorizeHttpRequests(auth->auth.requestMatchers("/", "/index.html", "/app.js", "/styles.css", "/api/**", "/error").permitAll()
    .anyRequest().authenticated())
    .formLogin(form->form.disable()).httpBasic(basic->basic.disable())
    .exceptionHandling(ex->ex.authenticationEntryPoint((req,res,e)->res.sendError(401,"Please sign in")))
   .build();
 }
}
