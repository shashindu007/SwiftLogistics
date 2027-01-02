package lk.swiftlogistics.order.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.util.WebUtils;

/** Who can call which address. */
@Configuration
class SecurityConfig {

    private static final Set<String> PUBLIC_PATHS =
            Set.of("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/logout");

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) throws Exception {

        // Sends "not logged in" and "wrong role" to ApiErrors, so all errors have the same format.
        AuthenticationEntryPoint notLoggedIn =
                (request, response, exception) -> errors.resolveException(request, response, null, exception);
        AccessDeniedHandler wrongRole =
                (request, response, exception) -> errors.resolveException(request, response, null, exception);

        return http
                .authorizeHttpRequests(rules -> rules
                        // ASYNC is the end of a live connection. Its login was checked at the start and can be old now.
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_PATHS.toArray(String[]::new)).permitAll()
                        .requestMatchers("/api/v1/drivers/**", "/api/v1/sagas/**", "/api/v1/dead-letters/**",
                                "/api/v1/routes/**", "/api/v1/demo/**")
                                .hasRole("OPERATOR")
                        .requestMatchers("/api/v1/driver/**").hasRole("DRIVER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders").hasRole("CLIENT")
                        .requestMatchers("/api/v1/orders/**").hasAnyRole("CLIENT", "OPERATOR")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(tokens -> tokens
                        .bearerTokenResolver(this::readToken)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(roleFromToken()))
                        .authenticationEntryPoint(notLoggedIn)
                        .accessDeniedHandler(wrongRole))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(notLoggedIn)
                        .accessDeniedHandler(wrongRole))
                // The server keeps no session, so any copy of the service can answer any request.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // The cookie is SameSite=Strict, so another website cannot use it.
                .csrf(csrf -> csrf.disable())
                // This rule (HSTS) is for all ports of a host name. On localhost, it would also stop the
                // development server of the website, which has no HTTPS. Caddy sends HTTP to HTTPS anyway.
                .headers(headers -> headers.httpStrictTransportSecurity(hsts -> hsts.disable()))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    private String readToken(HttpServletRequest request) {
        // An old or broken cookie must not stop a user from logging in again.
        if (PUBLIC_PATHS.contains(request.getRequestURI())) {
            return null;
        }
        Cookie cookie = WebUtils.getCookie(request, SessionCookie.NAME);
        return cookie == null ? null : cookie.getValue();
    }

    private JwtAuthenticationConverter roleFromToken() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(SessionCookie.ROLE_CLAIM);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
