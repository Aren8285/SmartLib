package com.smartlib;

import com.smartlib.controller.BridgeController;
import com.smartlib.dto.BridgeDtos;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class BridgeControllerAuthorizationTest {

    private String roleFor(String method, Class<?>... parameters) throws Exception {
        Method target = BridgeController.class.getMethod(method, parameters);
        PreAuthorize gate = target.getAnnotation(PreAuthorize.class);
        assertThat(gate).as("missing @PreAuthorize on " + method).isNotNull();
        return gate.value();
    }

    @Test
    void librarianEndpointsAreLibrarianOnly() throws Exception {
        assertThat(roleFor("create", Authentication.class, BridgeDtos.ResourceRequest.class))
                .isEqualTo("hasRole('LIBRARIAN')");
        assertThat(roleFor("update", String.class, BridgeDtos.ResourceRequest.class))
                .isEqualTo("hasRole('LIBRARIAN')");
        assertThat(roleFor("delete", String.class)).isEqualTo("hasRole('LIBRARIAN')");
        assertThat(roleFor("list", String.class, String.class,
                com.smartlib.model.ResourceType.class, boolean.class, int.class, int.class))
                .isEqualTo("hasRole('LIBRARIAN')");
        assertThat(roleFor("suggest", String.class)).isEqualTo("hasRole('LIBRARIAN')");
        assertThat(roleFor("stats")).isEqualTo("hasRole('LIBRARIAN')");
    }

    @Test
    void studentEndpointsAreStudentOnly() throws Exception {
        assertThat(roleFor("forBook", String.class, Authentication.class))
                .isEqualTo("hasRole('STUDENT')");
        assertThat(roleFor("open", String.class)).isEqualTo("hasRole('STUDENT')");
        assertThat(roleFor("markRead", String.class, Authentication.class))
                .isEqualTo("hasRole('STUDENT')");
        assertThat(roleFor("myReads", Authentication.class)).isEqualTo("hasRole('STUDENT')");
    }
}
