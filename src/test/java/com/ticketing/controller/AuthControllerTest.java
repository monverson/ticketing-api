package com.ticketing.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketing.IntegrationTest;
import com.ticketing.exception.ErrorCode;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

class AuthControllerTest extends IntegrationTest {

    @Test
    void registerCreatesACustomer() {
        String email = newEmail();
        MvcTestResult result = post("/api/auth/register", null,
                "{\"email\":\"%s\",\"password\":\"Secret123!\",\"roles\":[\"ADMIN\"]}".formatted(email));

        assertThat(status(result)).isEqualTo(201);
        JsonNode user = body(result);
        assertThat(user.get("email").asString()).isEqualTo(email);
        assertThat(user.get("roles")).hasSize(1);
        assertThat(user.get("roles").get(0).asString()).isEqualTo("CUSTOMER");
        assertThat(user.has("password")).isFalse();
        assertThat(user.has("passwordHash")).isFalse();

        assertThat(login(email, "Secret123!").get("accessToken").asString()).isNotBlank();
    }

    @Test
    void registerRejectsAnEmailThatIsAlreadyUsed() {
        String body = "{\"email\":\"%s\",\"password\":\"Secret123!\"}".formatted(newEmail());
        assertThat(status(post("/api/auth/register", null, body))).isEqualTo(201);

        assertError(post("/api/auth/register", null, body), ErrorCode.EMAIL_ALREADY_REGISTERED);
    }

    @Test
    void registerValidatesTheBody() {
        MvcTestResult result = post("/api/auth/register", null, "{\"email\":\"not-an-email\",\"password\":\"short\"}");

        assertError(result, ErrorCode.VALIDATION_FAILED);
        assertThat(body(result).get("message").asString()).contains("email").contains("password");
    }

    @Test
    void loginReturnsTokensThatWork() {
        JsonNode tokens = login(CUSTOMER_1, "Customer123!");

        assertThat(tokens.get("tokenType").asString()).isEqualTo("Bearer");
        assertThat(tokens.get("expiresIn").asLong()).isEqualTo(900);
        assertThat(tokens.get("refreshToken").asString()).isNotBlank();
        assertThat(status(get("/api/events", tokens.get("accessToken").asString()))).isEqualTo(200);
    }

    @Test
    void loginFailsTheSameWayForAWrongPasswordAndAnUnknownEmail() {
        assertError(post("/api/auth/login", null,
                "{\"email\":\"%s\",\"password\":\"wrong\"}".formatted(CUSTOMER_1)), ErrorCode.INVALID_CREDENTIALS);
        assertError(post("/api/auth/login", null,
                "{\"email\":\"nobody@ticketing.local\",\"password\":\"wrong\"}"), ErrorCode.INVALID_CREDENTIALS);
    }

    @Test
    void refreshReturnsANewTokenPair() {
        String refreshToken = login(CUSTOMER_1, "Customer123!").get("refreshToken").asString();

        MvcTestResult result = post("/api/auth/refresh", null, "{\"refreshToken\":\"%s\"}".formatted(refreshToken));

        assertThat(status(result)).isEqualTo(200);
        assertThat(status(get("/api/events", body(result).get("accessToken").asString()))).isEqualTo(200);
    }

    @Test
    void refreshWorksWhenTheClientStillSendsItsOldAccessToken() {
        String refreshToken = login(CUSTOMER_1, "Customer123!").get("refreshToken").asString();

        MvcTestResult result = post("/api/auth/refresh", "expired.or.garbage",
                "{\"refreshToken\":\"%s\"}".formatted(refreshToken));

        assertThat(status(result)).isEqualTo(200);
    }

    @Test
    void aRefreshTokenIsNotAcceptedAsAnAccessToken() {
        String refreshToken = login(CUSTOMER_1, "Customer123!").get("refreshToken").asString();

        assertError(get("/api/events", refreshToken), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void anAccessTokenIsNotAcceptedAsARefreshToken() {
        String accessToken = tokenFor(CUSTOMER_1);

        assertError(post("/api/auth/refresh", null, "{\"refreshToken\":\"%s\"}".formatted(accessToken)),
                ErrorCode.INVALID_REFRESH_TOKEN);
        assertError(post("/api/auth/refresh", null, "{\"refreshToken\":\"garbage\"}"),
                ErrorCode.INVALID_REFRESH_TOKEN);
    }

    @Test
    void requestsWithoutAValidTokenGet401() {
        MvcTestResult noToken = get("/api/events", null);
        assertError(noToken, ErrorCode.UNAUTHORIZED);
        assertThat(noToken.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");

        // change the last character of the signature
        String token = tokenFor(CUSTOMER_1);
        char last = token.charAt(token.length() - 1);
        String tampered = token.substring(0, token.length() - 1) + (last == 'A' ? 'B' : 'A');
        assertError(get("/api/events", tampered), ErrorCode.UNAUTHORIZED);
    }

    private String newEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }
}
