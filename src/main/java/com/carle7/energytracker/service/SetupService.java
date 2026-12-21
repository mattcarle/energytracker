package com.carle7.energytracker.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * First-run setup: the Octopus Energy API credentials (and optionally the Growatt token), entered once by an admin.
 * Accounts and passwords live at the shared identity provider, so there is no admin account to create here.
 */
@Service
public class SetupService {

    private final OctopusCredentialsService octopusCredentialsService;
    private final GrowattCredentialsService growattCredentialsService;

    public SetupService(OctopusCredentialsService octopusCredentialsService,
                        GrowattCredentialsService growattCredentialsService) {
        this.octopusCredentialsService = octopusCredentialsService;
        this.growattCredentialsService = growattCredentialsService;
    }

    /** True until Octopus credentials have been saved. */
    public boolean isSetupRequired() {
        return !octopusCredentialsService.hasCredentials();
    }

    /**
     * Stores the Octopus credentials and the optional Growatt token in one transaction, so a bad account number/token
     * can't leave setup half-done. A blank/null growattApiToken (the wizard's Growatt step can be skipped) saves no
     * Growatt credentials, which is not an error.
     */
    @Transactional
    public void setup(String octopusAccountNumber, String octopusAuthToken, String growattApiToken) {
        if (!isSetupRequired()) {
            throw new IllegalStateException("Setup has already been completed");
        }
        octopusCredentialsService.saveCredentials(octopusAccountNumber, octopusAuthToken);
        if (growattApiToken != null && !growattApiToken.isBlank()) {
            growattCredentialsService.saveToken(growattApiToken);
        }
    }
}
