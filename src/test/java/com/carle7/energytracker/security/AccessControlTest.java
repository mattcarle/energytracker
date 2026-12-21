package com.carle7.energytracker.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AccessControlTest {

    @Autowired
    MockMvc mvc;

    @Test
    void identityProviderRolesMapToAppRoles() {
        assertThat(RoleMappingOidcUserService.authoritiesFor(List.of("energytracker-admin")).stream()
                .map(GrantedAuthority::getAuthority)).containsExactly("ROLE_ADMIN");
        assertThat(RoleMappingOidcUserService.authoritiesFor(List.of("energytracker-user")).stream()
                .map(GrantedAuthority::getAuthority)).containsExactly("ROLE_USER");
        assertThat(RoleMappingOidcUserService.authoritiesFor(List.of("wordwang-admin"))).isEmpty();
    }

    @Test
    void loggedOutGetsUnauthorizedFromTheApiButCanReadStatus() throws Exception {
        mvc.perform(get("/api/meters")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.user").doesNotExist());
    }

    @Test
    void accountWithoutARoleIsForbiddenAndToldSo() throws Exception {
        mvc.perform(get("/api/auth/status").with(oidcLogin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasAccess").value(false));
        mvc.perform(get("/api/meters").with(oidcLogin())).andExpect(status().isForbidden());
    }

    @Test
    void viewOnlyUserCannotUseAdminEndpoints() throws Exception {
        var user = oidcLogin().authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER"));
        mvc.perform(get("/api/auth/status").with(user)).andExpect(jsonPath("$.user.role").value("USER"));
        mvc.perform(post("/api/load/usage").with(user).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isForbidden());
    }
}
