package com.carle7.energytracker.config;

import com.carle7.energytracker.security.CsrfCookieFilter;
import com.carle7.energytracker.security.RoleMappingOidcUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Login is delegated to the shared identity provider (Keycloak, the carle7-auth repo) with oauth2Login: this app has no
 * passwords or user table of its own. The browser is sent to {@code /api/auth/login}, then to the provider, and comes
 * back through Spring Security's callback. Roles come from the provider (see RoleMappingOidcUserService).
 */
@Configuration
@EnableConfigurationProperties(AppProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    // See application.properties - scopes the CSRF cookie to this instance's own path prefix,
    // same as the session cookie (server.servlet.session.cookie.path), so a second instance of
    // this app sharing the domain under a different prefix doesn't clobber this one's cookies.
    @Value("${app.base-path}")
    private String appBasePath;

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AppProperties props,
            ObjectMapper mapper,
            ClientRegistrationRepository registrations,
            RoleMappingOidcUserService oidcUserService) throws Exception {

        CookieCsrfTokenRepository csrfTokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfTokenRepository.setCookiePath(appBasePath);

        http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .ignoringRequestMatchers("/h2-console/**"))
                .headers(headers -> headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin))
                .authorizeHttpRequests(auth -> auth
                        // first-run setup (Octopus/Growatt credentials) is for an admin
                        .requestMatchers("/api/auth/setup").hasRole("ADMIN")
                        // status, the login start, the provider's callback and logout
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/load/**").hasRole("ADMIN")
                        .requestMatchers("/api/growatt/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").hasAnyRole("ADMIN", "USER")
                        .anyRequest().permitAll())
                .oauth2Login(login -> login
                        .authorizationEndpoint(endpoint -> endpoint
                                .baseUri(OidcConfig.AUTHORIZATION_PATH)
                                .authorizationRequestResolver(authorizationRequestResolver(registrations)))
                        .redirectionEndpoint(endpoint -> endpoint.baseUri(OidcConfig.CALLBACK_PATH + "/*"))
                        .userInfoEndpoint(info -> info.oidcUserService(oidcUserService))
                        // Back to the app, under its public base URL (the app is served under a path prefix).
                        .successHandler((request, response, authentication) ->
                                response.sendRedirect(props.baseUrl() + "/"))
                        .failureHandler((request, response, exception) -> {
                            log.warn("Login failed: {}", exception.getMessage());
                            response.sendRedirect(props.baseUrl() + "/?loginFailed=1");
                        }))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        // Also ends the identity provider's session; otherwise "Log in" would sign straight back in.
                        // The SPA navigates to the returned URL (a fetch can't follow a cross-site redirect).
                        .logoutSuccessHandler((request, response, authentication) -> {
                            // ?loggedOut=1 makes the SPA show a "logged out" page instead of sending the visitor straight back to the login.
                            String back = props.baseUrl() + "/?loggedOut=1";
                            String url = back;
                            if (authentication != null && authentication.getPrincipal() instanceof OidcUser oidc
                                    && oidc.getIdToken() != null) {
                                url = props.oidc().issuer() + "/protocol/openid-connect/logout?id_token_hint="
                                        + encode(oidc.getIdToken().getTokenValue())
                                        + "&post_logout_redirect_uri=" + encode(back);
                            }
                            response.setStatus(HttpStatus.OK.value());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            mapper.writeValue(response.getOutputStream(), Map.of("logoutUrl", url));
                        }))
                .exceptionHandling(ex -> ex
                        // API clients get a 401 instead of a redirect to a login page.
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Forbidden")))
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable);

        return http.build();
    }

    /** Adds PKCE to the authorization request. */
    private static OAuth2AuthorizationRequestResolver authorizationRequestResolver(ClientRegistrationRepository registrations) {
        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(registrations, OidcConfig.AUTHORIZATION_PATH);
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        return resolver;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
