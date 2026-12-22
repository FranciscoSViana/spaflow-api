package com.spaflow.website.adapter.in.web;

import com.spaflow.website.application.port.in.WebsiteUseCase;
import com.spaflow.website.application.port.in.WebsiteUseCase.EditorState;
import com.spaflow.website.application.port.in.WebsiteUseCase.VersionDetails;
import com.spaflow.website.application.port.in.WebsiteUseCase.VersionSummary;
import com.spaflow.website.domain.model.WebsiteContent;
import com.spaflow.website.domain.model.WebsiteKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebsiteAdminControllerF9Test {

    private final WebsiteUseCase website =
            mock(WebsiteUseCase.class);

    private final WebsiteAdminController controller =
            new WebsiteAdminController(website);

    private final UUID actorId =
            UUID.randomUUID();

    private final UUID tenantId =
            UUID.randomUUID();

    private final String siteKey =
            tenantId.toString();

    private final WebsiteKey key =
            WebsiteKey.tenant(tenantId);

    private final WebsiteContent content =
            WebsiteContent.defaultTenant("Spa da Lu");

    @Test
    void shouldReadTenantEditor() {

        var editor = editorState(1);

        when(website.getEditor(key))
                .thenReturn(editor);

        var response = controller.getEditor(siteKey);

        assertNoStore(response);
        assertSame(editor, response.getBody());

        verify(website).getEditor(key);
    }

    @Test
    void shouldReadPlatformEditor() {

        var platform = WebsiteKey.parse("platform");

        var editor = new EditorState(
                "platform",
                0L,
                null,
                null,
                null,
                null
        );

        when(website.getEditor(platform))
                .thenReturn(editor);

        var response =
                controller.getEditor("platform");

        assertNoStore(response);
        assertSame(editor, response.getBody());

        verify(website).getEditor(platform);
    }

    @Test
    void shouldSaveDraftWithExpectedRevisionAndActor() {

        var editor = editorState(2);

        when(website.save(
                key,
                1L,
                content,
                actorId
        )).thenReturn(editor);

        var response = controller.save(
                siteKey,
                new WebsiteAdminController.SaveDraftRequest(
                        1L,
                        content
                ),
                authenticatedActor(actorId.toString())
        );

        assertNoStore(response);

        assertSame(editor, response.getBody());

        verify(website).save(
                key,
                1L,
                content,
                actorId
        );
    }

    @Test
    void shouldPublishWebsite() {

        var editor = editorState(3);

        when(website.publish(
                key,
                2L,
                actorId
        )).thenReturn(editor);

        var response = controller.publish(
                siteKey,
                new WebsiteAdminController.RevisionRequest(2L),
                authenticatedActor(actorId.toString())
        );

        assertNoStore(response);
        assertSame(editor, response.getBody());

        verify(website).publish(
                key,
                2L,
                actorId
        );
    }

    @Test
    void shouldUnpublishWebsite() {

        var editor = editorState(4);

        when(website.unpublish(
                key,
                3L,
                actorId
        )).thenReturn(editor);

        var response = controller.unpublish(
                siteKey,
                new WebsiteAdminController.RevisionRequest(3L),
                authenticatedActor(actorId.toString())
        );

        assertNoStore(response);
        assertSame(editor, response.getBody());

        verify(website).unpublish(
                key,
                3L,
                actorId
        );
    }

    @Test
    void shouldListWebsiteVersions() {

        var version = new VersionSummary(
                1,
                actorId,
                Instant.parse("2026-12-22T12:00:00Z")
        );

        var history = List.of(version);

        when(website.history(key, 0, 20))
                .thenReturn(history);

        var response = controller.history(
                siteKey,
                0,
                20
        );

        assertNoStore(response);
        assertEquals(history, response.getBody());

        verify(website).history(key, 0, 20);
    }

    @Test
    void shouldReadSpecificWebsiteVersion() {

        var version = new VersionDetails(
                2,
                actorId,
                Instant.parse("2026-12-22T12:00:00Z"),
                content
        );

        when(website.getVersion(key, 2))
                .thenReturn(version);

        var response = controller.version(
                siteKey,
                2
        );

        assertNoStore(response);
        assertSame(version, response.getBody());

        verify(website).getVersion(key, 2);
    }

    @Test
    void shouldRestorePreviousWebsiteVersion() {

        var editor = editorState(5);

        when(website.restore(
                key,
                4L,
                1,
                actorId
        )).thenReturn(editor);

        var response = controller.restore(
                siteKey,
                new WebsiteAdminController.RestoreRequest(
                        4L,
                        1
                ),
                authenticatedActor(actorId.toString())
        );

        assertNoStore(response);
        assertSame(editor, response.getBody());

        verify(website).restore(
                key,
                4L,
                1,
                actorId
        );
    }

    @Test
    void shouldRejectMissingAuthenticationForMutation() {

        assertThrows(
                AccessDeniedException.class,
                () -> controller.publish(
                        siteKey,
                        new WebsiteAdminController.RevisionRequest(0L),
                        null
                )
        );

        verifyNoInteractions(website);
    }

    @Test
    void shouldRejectNonJwtAuthentication() {

        var authentication =
                mock(Authentication.class);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.unpublish(
                        siteKey,
                        new WebsiteAdminController.RevisionRequest(0L),
                        authentication
                )
        );

        verifyNoInteractions(website);
    }

    @Test
    void shouldRejectUnauthenticatedJwt() {

        var authentication =
                mock(JwtAuthenticationToken.class);

        when(authentication.isAuthenticated())
                .thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.publish(
                        siteKey,
                        new WebsiteAdminController.RevisionRequest(0L),
                        authentication
                )
        );

        verifyNoInteractions(website);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "invalid",
            "not-a-uuid",
            "owner@example.com"
    })
    void shouldRejectInvalidJwtSubject(String subject) {

        var authentication =
                authenticatedActor(subject);

        assertThrows(
                AccessDeniedException.class,
                () -> controller.save(
                        siteKey,
                        new WebsiteAdminController.SaveDraftRequest(
                                0L,
                                content
                        ),
                        authentication
                )
        );

        verifyNoInteractions(website);
    }

    private JwtAuthenticationToken authenticatedActor(
            String subject
    ) {

        var jwt = mock(Jwt.class);

        when(jwt.getSubject()).thenReturn(subject);

        var authentication =
                mock(JwtAuthenticationToken.class);

        when(authentication.getToken())
                .thenReturn(jwt);

        when(authentication.isAuthenticated())
                .thenReturn(true);

        return authentication;
    }

    private EditorState editorState(long revision) {

        return new EditorState(
                siteKey,
                revision,
                1,
                null,
                null,
                content
        );
    }

    private void assertNoStore(ResponseEntity<?> response) {

        assertEquals(
                200,
                response.getStatusCode().value()
        );

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );
    }
}
