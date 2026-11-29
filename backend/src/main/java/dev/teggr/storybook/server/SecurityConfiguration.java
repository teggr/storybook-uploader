package dev.teggr.storybook.server;

import com.codename1.backend.annotations.Bean;
import com.codename1.backend.annotations.Configuration;
import com.codename1.backend.security.HeaderWriterFilter;
import com.codename1.backend.security.HttpSecurity;
import com.codename1.backend.security.SecurityFilterChain;
import com.codename1.backend.security.SessionCreationPolicy;

@Configuration
public class SecurityConfiguration {
    @Bean
    public SecurityFilterChain security(HttpSecurity http, LocalSecurity local) {
        http.csrf(csrf -> csrf.disable());
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        http.addFilterBefore(local, HeaderWriterFilter.class);
        return http.build();
    }
}
