package com.demo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the app on a real port, because error pages and session cookies need the servlet container. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"demo.users=aisha,ben", "demo.password=test-password", "logging.config=classpath:logback-test.xml"})
@ExtendWith(OutputCaptureExtension.class)
class DynatraceDemoApplicationTests {

    @Autowired
    private TestRestTemplate http;

    @Autowired
    private com.demo.store.LoginRecords loginRecords;

    @BeforeEach
    void setUp() {
        // The JDK client does not follow redirects, so the tests can check them
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        loginRecords.setEnabled(false);
    }

    @Test
    void normalAndErrorBehaveAsInV1() {
        ResponseEntity<Map> normal = http.getForEntity("/normal", Map.class);
        assertThat(normal.getStatusCode().value()).isEqualTo(200);
        assertThat(normal.getBody()).containsEntry("status", "success").containsEntry("result", 4200);

        ResponseEntity<Map> error = http.getForEntity("/error", Map.class);
        assertThat(error.getStatusCode().value()).isEqualTo(500);
        assertThat(error.getBody()).containsEntry("exception", "java.lang.ArithmeticException")
            .containsEntry("message", "/ by zero").containsKey("trace");

        // In a browser, /error keeps Spring Boot's own page and does not get the store's
        assertThat(get("/error", null).getBody()).contains("Whitelabel Error Page");
    }

    @Test
    void pagesNeedASignIn() {
        for (String path : List.of("/app", "/app/products", "/app/report", "/app/settings")) {
            ResponseEntity<String> response = get(path, null);
            assertThat(response.getStatusCode().value()).as(path).isEqualTo(302);
            assertThat(response.getHeaders().getLocation().getPath()).isEqualTo("/app/login");
        }
        post("/app/settings/login-records", null, "enabled", "true");
        assertThat(loginRecords.isEnabled()).isFalse();
    }

    @Test
    void wrongPasswordOrUserIsRefused() {
        assertThat(signIn("aisha", "wrong").getHeaders().getLocation().getQuery()).isEqualTo("failed");
        assertThat(signIn("nobody", "test-password").getHeaders().getLocation().getQuery()).isEqualTo("failed");
    }

    @Test
    void pagesCarryTheUserIdForRum() {
        String cookie = cookie(signIn(" Aisha ", "test-password"));
        for (String path : List.of("/app", "/app/products", "/app/orders", "/app/search", "/app/settings")) {
            ResponseEntity<String> page = get(path, cookie);
            assertThat(page.getStatusCode().value()).as(path).isEqualTo(200);
            assertThat(page.getBody()).as(path).contains("data-user=\"aisha\"").contains("/app/assets/rum.js");
        }
    }

    @Test
    void anOrderShowsUpInOrders() {
        String cookie = cookie(signIn("ben", "test-password"));
        post("/app/orders", cookie, "product", "headset");
        assertThat(get("/app/orders", cookie).getBody()).contains("Wireless headset");
        assertThat(post("/app/orders", cookie, "product", "unknown").getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void reportDividesByZero(CapturedOutput output) {
        String cookie = cookie(signIn("aisha", "test-password"));
        ResponseEntity<String> report = get("/app/report", cookie);
        assertThat(report.getStatusCode().value()).isEqualTo(500);
        assertThat(report.getBody()).contains("Something went wrong").contains("data-user=\"aisha\"");
        assertThat(output).contains("[REPORT] Divide by zero exception");
    }

    @Test
    void signOutEndsTheSession() {
        String cookie = cookie(signIn("aisha", "test-password"));
        post("/app/logout", cookie, "x", "");
        assertThat(get("/app", cookie).getStatusCode().value()).isEqualTo(302);
    }

    @Test
    void loginRecordsAreOffUntilSwitchedOn(CapturedOutput output) {
        String cookie = cookie(signIn("aisha", "test-password"));
        post("/app/settings/sample-trip", cookie, "x", "");
        assertThat(output).doesNotContain("\"action\":\"login\"");

        post("/app/settings/login-records", cookie, "enabled", "true");
        signIn("ben", "wrong");
        assertThat(output).contains("\"username\":\"ben\",\"outcome\":\"failure\",\"client_ip\":\"192.0.2.7\"")
            .contains("\"geo\":{\"country\":\"MY\"}");
        assertThat(output).doesNotContain("São Paulo");

        post("/app/settings/sample-trip", cookie, "x", "");
        assertThat(output).contains("\"city\":\"Kuala Lumpur\"").contains("\"city\":\"São Paulo\"");
    }

    private ResponseEntity<String> signIn(String user, String password) {
        return post("/app/login", null, "username", user, "password", password);
    }

    private static String cookie(ResponseEntity<String> response) {
        String cookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(cookie).startsWith("DTDEMO_SESSION=").contains("HttpOnly").contains("SameSite=Lax");
        return cookie.split(";")[0];
    }

    private ResponseEntity<String> get(String path, String cookie) {
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(cookie)), String.class);
    }

    private ResponseEntity<String> post(String path, String cookie, String... form) {
        LinkedMultiValueMap<String, String> body = new LinkedMultiValueMap<>();
        for (int i = 0; i < form.length; i += 2) {
            body.add(form[i], form[i + 1]);
        }
        HttpHeaders headers = headers(cookie);
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }

    private static HttpHeaders headers(String cookie) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.TEXT_HTML));
        headers.set("X-Forwarded-For", "192.0.2.7, 10.0.0.1");
        headers.set("CF-IPCountry", "MY");
        if (cookie != null) {
            headers.set(HttpHeaders.COOKIE, cookie);
        }
        return headers;
    }
}
