package com.carle7.energytracker.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;

/**
 * The shared identity provider (Keycloak realm {@code carle7}). Endpoints are derived from the issuer rather than
 * discovered, so the app still starts when the identity provider is briefly unavailable.
 */
@Configuration
public class OidcConfig {

    public static final String REGISTRATION_ID = "keycloak";
    /** Where the browser starts a login; relative to the app's own base (see SecurityConfig). */
    public static final String AUTHORIZATION_PATH = "/api/auth/oauth2/authorization";
    public static final String CALLBACK_PATH = "/api/auth/oauth2/callback";

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository(AppProperties props) {
        String issuer = props.oidc().issuer();
        String endpoints = issuer + "/protocol/openid-connect";
        ClientRegistration registration = ClientRegistration.withRegistrationId(REGISTRATION_ID)
                .clientName("carle7.com")
                .clientId(props.oidc().clientId())
                .clientSecret(props.oidc().clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                // The app is served under a path prefix that the edge proxy strips, so say exactly what the browser sees.
                .redirectUri(props.baseUrl() + CALLBACK_PATH + "/" + REGISTRATION_ID)
                .scope("openid", "profile", "email")
                .issuerUri(issuer)
                .authorizationUri(endpoints + "/auth")
                .tokenUri(endpoints + "/token")
                .jwkSetUri(endpoints + "/certs")
                .userInfoUri(endpoints + "/userinfo")
                .userNameAttributeName("sub")
                .build();
        return new InMemoryClientRegistrationRepository(registration);
    }
}
