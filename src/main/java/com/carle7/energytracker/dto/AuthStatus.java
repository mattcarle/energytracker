package com.carle7.energytracker.dto;

/**
 * What the single-page app needs to know about the current login. {@code user} is null when logged out; {@code hasAccess}
 * is false for an account that has neither energytracker role (it must be given one at the identity provider);
 * {@code setupRequired} only matters to an admin (the Octopus credentials have not been entered yet).
 */
public record AuthStatus(Account user, boolean hasAccess, boolean setupRequired) {

    /** {@code role} is ADMIN or USER, or null when the account has no access. */
    public record Account(String name, String email, String role) {
    }
}
