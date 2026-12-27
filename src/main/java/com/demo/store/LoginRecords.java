package com.demo.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Login records for the log side of the Impossible Travel Detector. Off at every start, so that
 * RUM-only detection can be tested without log data. The field names match the detector's example queries.
 */
@Component
public class LoginRecords {

    private static final Logger logger = LoggerFactory.getLogger(LoginRecords.class);
    private static final Logger records = LoggerFactory.getLogger("login-records");
    private static final int MAX_USERNAME = 64;

    private final ObjectMapper json;
    private volatile boolean enabled;

    public LoginRecords(ObjectMapper json) {
        this.json = json;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        logger.info("Impossible Travel login records switched {}", enabled ? "ON" : "OFF");
    }

    /** One real sign-in attempt, with the visitor's IP address and whatever location Cloudflare added. */
    public void signIn(HttpServletRequest request, String username, boolean success) {
        if (!enabled) {
            return;
        }
        String user = DemoUsers.normalise(username);
        if (user.length() > MAX_USERNAME) {
            user = user.substring(0, MAX_USERNAME);
        }
        write(user, success, clientIp(request), cloudflareLocation(request), false);
    }

    /** Two invented sign-ins, too far apart for one person. Returns false when the switch is off. */
    public boolean sampleTrip(String user) {
        if (!enabled) {
            return false;
        }
        // 203.0.113.0/24 and 198.51.100.0/24 are reserved for documentation, so they belong to nobody
        write(user, true, "203.0.113.10", location("MY", "Kuala Lumpur", "Kuala Lumpur", 3.139, 101.6869), true);
        write(user, true, "198.51.100.20", location("BR", "São Paulo", "São Paulo", -23.5505, -46.6333), true);
        return true;
    }

    private void write(String user, boolean success, String ip, Map<String, Object> geo, boolean simulated) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("timestamp", Instant.now().toString());
        event.put("action", "login");
        event.put("application", "dynatrace-demo");
        event.put("username", user);
        event.put("outcome", success ? "success" : "failure");
        event.put("client_ip", ip);
        event.put("request_id", UUID.randomUUID().toString());
        event.put("simulated", simulated);
        if (!geo.isEmpty()) {
            event.put("geo", geo);
        }
        try {
            records.info("{}", json.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            logger.warn("Could not write a login record", e);
        }
    }

    /** The first X-Forwarded-For entry, as Dynatrace does it, or the connection's address without a proxy. */
    static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        return forwarded == null || forwarded.isBlank()
            ? request.getRemoteAddr()
            : forwarded.split(",", 2)[0].trim();
    }

    /** CF-IPCountry, plus the city and coordinates if "Add visitor location headers" is on in Cloudflare. */
    private static Map<String, Object> cloudflareLocation(HttpServletRequest request) {
        return location(header(request, "cf-ipcountry"), header(request, "cf-region"), header(request, "cf-ipcity"),
            number(header(request, "cf-iplatitude")), number(header(request, "cf-iplongitude")));
    }

    private static Map<String, Object> location(String country, String region, String city, Double lat, Double lon) {
        Map<String, Object> geo = new LinkedHashMap<>();
        // XX is Cloudflare's code for an unknown country
        if (country == null || country.equals("XX")) {
            return geo;
        }
        geo.put("country", country);
        if (region != null) {
            geo.put("region", region);
        }
        if (city != null) {
            geo.put("city", city);
        }
        if (lat != null && lon != null) {
            geo.put("lat", lat);
            geo.put("lon", lon);
        }
        return geo;
    }

    /** Cloudflare sends UTF-8, while servlet containers read header bytes as ISO-8859-1. */
    private static String header(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        return value == null || value.isBlank()
            ? null
            : new String(value.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8).trim();
    }

    private static Double number(String value) {
        try {
            double number = value == null ? Double.NaN : Double.parseDouble(value);
            return Double.isFinite(number) ? number : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
