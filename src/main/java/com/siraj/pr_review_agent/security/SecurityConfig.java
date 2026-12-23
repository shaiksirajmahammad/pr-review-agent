package com.siraj.pr_review_agent.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

/**
 * Who can call what.
 * <pre>
 *  public   /, /index.html, /api/me, /auth/logout, /oauth2/**, /login/**,
 *           POST /webhook/github (protected by its HMAC signature instead)
 *  viewer   GET /review, POST /review-agent (preview), GET /reviews/**
 *  admin    POST /review-agent?post=true (checked in ReviewController)
 * </pre>
 * Two modes:
 * <ul>
 *   <li><b>GitHub login</b> (GITHUB_OAUTH_CLIENT_ID set): "Sign in with GitHub" issues a JWT cookie.</li>
 *   <li><b>Local</b> (not set): requests from this machine are admin; everything else is refused.</li>
 * </ul>
 * The server keeps no sessions (except briefly during the GitHub sign-in redirect), so CSRF
 * tokens are not used; the SameSite=Strict cookie stops other sites from sending it.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService, UserRoles userRoles,
                                                   @Value("${security.github-oauth.client-id:}") String clientId,
                                                   @Value("${security.github-oauth.client-secret:}") String clientSecret)
            throws Exception {
        boolean githubLogin = !clientId.isBlank() && !clientSecret.isBlank();

        http.csrf(csrf -> csrf.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(
                        githubLogin ? SessionCreationPolicy.IF_REQUIRED : SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/index.html", "/favicon.ico", "/error").permitAll()
                        .requestMatchers("/api/me", "/auth/logout").permitAll()
                        .requestMatchers("/oauth2/**", "/login/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/webhook/github").permitAll()
                        .requestMatchers("/review", "/review-agent", "/reviews/**").hasRole(UserRoles.VIEWER)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs
                        .bearerTokenResolver(new CookieBearerTokenResolver())
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .jwt(jwt -> jwt.decoder(jwtService.decoder())
                                .jwtAuthenticationConverter(rolesFromJwt())))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));

        if (githubLogin) {
            if (!userRoles.hasAdmins()) {
                log.warn("Sign in with GitHub is on but APP_ADMINS is empty: nobody can post reviews from the dashboard");
            }
            http.oauth2Login(login -> login
                    .clientRegistrationRepository(githubRegistration(clientId, clientSecret))
                    .successHandler(new GitHubLoginSuccessHandler(jwtService, userRoles))
                    .failureHandler((request, response, ex) -> response.sendRedirect("/?login=failed")));
            log.info("Dashboard security: Sign in with GitHub");
        } else {
            http.addFilterBefore(new LocalModeFilter(), AuthorizationFilter.class);
            log.warn("Dashboard security: local mode (GITHUB_OAUTH_CLIENT_ID not set). "
                    + "Only requests from this machine are allowed, as admin.");
        }
        return http.build();
    }

    /** Turns the JWT's "roles" claim into ROLE_ADMIN / ROLE_VIEWER authorities. */
    static JwtAuthenticationConverter rolesFromJwt() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    private static ClientRegistrationRepository githubRegistration(String clientId, String clientSecret) {
        return new InMemoryClientRegistrationRepository(CommonOAuth2Provider.GITHUB.getBuilder("github")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .build());
    }
}
