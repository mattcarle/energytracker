package com.carle7.energytracker.controller;

import com.carle7.energytracker.config.AppProperties;
import com.carle7.energytracker.config.OidcConfig;
import com.carle7.energytracker.dto.AuthStatus;
import com.carle7.energytracker.dto.DataIntegrityReport;
import com.carle7.energytracker.dto.ErrorResponse;
import com.carle7.energytracker.dto.SetupRequest;
import com.carle7.energytracker.dto.SetupResponse;
import com.carle7.energytracker.service.DataIntegrityService;
import com.carle7.energytracker.service.GrowattService;
import com.carle7.energytracker.service.OctopusService;
import com.carle7.energytracker.service.SetupService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Login itself happens at the shared identity provider: the browser is sent to {@code /api/auth/login}, then on to the
 * provider, and comes back through Spring Security's callback (see SecurityConfig). Logout is {@code POST
 * /api/auth/logout}, also in SecurityConfig.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final SetupService setupService;
    private final OctopusService octopusService;
    private final GrowattService growattService;
    private final DataIntegrityService dataIntegrityService;
    private final AppProperties props;

    public AuthController(SetupService setupService, OctopusService octopusService,
                          GrowattService growattService, DataIntegrityService dataIntegrityService,
                          AppProperties props) {
        this.setupService = setupService;
        this.octopusService = octopusService;
        this.growattService = growattService;
        this.dataIntegrityService = dataIntegrityService;
        this.props = props;
    }

    /** Public: tells the app whether to show the login, "no access", the setup wizard or the app itself. */
    @GetMapping("/status")
    public AuthStatus status(Authentication authentication) {
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof OidcUser oidc)) {
            return new AuthStatus(null, false, false);
        }
        String role = roleOf(authentication);
        boolean isAdmin = "ADMIN".equals(role);
        return new AuthStatus(new AuthStatus.Account(oidc.getFullName(), oidc.getEmail(), role),
                role != null, isAdmin && setupService.isSetupRequired());
    }

    /**
     * Starts a login: redirects to the identity provider. Absolute, because the app is served under a path prefix that
     * the edge proxy strips.
     */
    @GetMapping("/login")
    public void login(HttpServletResponse response) throws IOException {
        response.sendRedirect(props.baseUrl() + OidcConfig.AUTHORIZATION_PATH + "/" + OidcConfig.REGISTRATION_ID);
    }

    /** Admin only (see SecurityConfig): saves the Octopus/Growatt credentials, then loads the first data. */
    @PostMapping("/setup")
    public ResponseEntity<?> setup(@RequestBody SetupRequest request) {
        try {
            setupService.setup(request.getOctopusAccountNumber(), request.getOctopusAuthToken(),
                    request.getGrowattApiToken());
        } catch (IllegalStateException | IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(e.getMessage()));
        }

        OctopusService.AccountLoadResult accountLoad = octopusService.loadAccountData(false);
        OctopusService.UsageLoadResult usageLoad = octopusService.loadUsageData(false);
        DataIntegrityReport integrityReport = dataIntegrityService.checkDataIntegrity();

        // Both stay null when the wizard's Growatt step was skipped (no token submitted) - a
        // solar load is only attempted once the plant itself resolved successfully, same as the
        // standalone GrowattSettingsController flow.
        GrowattService.PlantLoadResult plantLoad = null;
        GrowattService.SolarLoadResult solarLoad = null;
        if (request.getGrowattApiToken() != null && !request.getGrowattApiToken().isBlank()) {
            plantLoad = growattService.loadPlant();
            if (plantLoad.getError() == null) {
                solarLoad = growattService.loadSolarData(false);
            }
        }

        return ResponseEntity.ok(new SetupResponse(accountLoad, usageLoad, integrityReport, plantLoad, solarLoad));
    }

    /** ADMIN, USER, or null for an account without either role. */
    private static String roleOf(Authentication authentication) {
        boolean admin = false;
        boolean user = false;
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            admin |= "ROLE_ADMIN".equals(authority.getAuthority());
            user |= "ROLE_USER".equals(authority.getAuthority());
        }
        return admin ? "ADMIN" : user ? "USER" : null;
    }
}
