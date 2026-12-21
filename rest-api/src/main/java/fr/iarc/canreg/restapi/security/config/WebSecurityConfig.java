package fr.iarc.canreg.restapi.security.config;

import fr.iarc.canreg.restapi.security.filter.RateLimitingFilter;
import fr.iarc.canreg.restapi.security.password.CustomPasswordEncoder;
import fr.iarc.canreg.restapi.security.service.CanregDbDetailService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

/**
 * Web security configuration, using Spring Security 6.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class WebSecurityConfig {

  @Autowired
  private CanregDbDetailService userDetailsService;

  @Value("${spring.h2.console.enabled:false}")
  private boolean h2ConsoleEnabled;

  @Value("${rateLimitRequestsPerMinute:120}")
  private int rateLimitRequestsPerMinute;

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new CustomPasswordEncoder();
  }

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http
        // Rate limit before authentication to throttle brute-force attempts
        .addFilterBefore(new RateLimitingFilter(rateLimitRequestsPerMinute), BasicAuthenticationFilter.class)
        // All requests sent to the Web Server must be authenticated
        .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
        // Use HTTP Basic authentication
        .httpBasic(Customizer.withDefaults())
        // Every request must reauthenticate
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(AbstractHttpConfigurer::disable)
        .authenticationProvider(authenticationProvider());
    if (h2ConsoleEnabled) {
      http.headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin));
    }
    return http.build();
  }

  @Bean
  public DaoAuthenticationProvider authenticationProvider() {
    final DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider(userDetailsService);
    authProvider.setPasswordEncoder(passwordEncoder());
    return authProvider;
  }

}