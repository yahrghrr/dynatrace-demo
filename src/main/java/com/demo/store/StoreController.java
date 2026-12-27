package com.demo.store;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.SessionAttribute;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The demo store: ordinary pages behind a sign-in, for Dynatrace RUM to watch. */
@Controller
@RequestMapping("/app")
public class StoreController {

    static final String USER = "user";
    private static final String ORDERS = "orders";
    private static final int MAX_ORDERS = 20;
    private static final int SEARCH_DELAY_MS = 3000;

    private static final Logger logger = LoggerFactory.getLogger(StoreController.class);

    private static final List<Product> PRODUCTS = List.of(
        new Product("keyboard", "Mechanical keyboard", 329),
        new Product("headset", "Wireless headset", 459),
        new Product("monitor", "27-inch monitor", 899),
        new Product("webcam", "HD webcam", 189),
        new Product("backpack", "Laptop backpack", 149),
        new Product("dock", "USB-C dock", 379));

    private final DemoUsers users;
    private final LoginRecords loginRecords;

    public StoreController(DemoUsers users, LoginRecords loginRecords) {
        this.users = users;
        this.loginRecords = loginRecords;
    }

    public record Product(String id, String name, int price) { }

    public record Order(String number, String product, int price, String time) { }

    @GetMapping({"", "/"})
    public String home(@SessionAttribute(ORDERS) List<Order> orders, Model model) {
        model.addAttribute("orderCount", orders.size());
        return "home";
    }

    // --- Sign-in ---

    @GetMapping("/login")
    public String loginPage(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(USER) != null) {
            return "redirect:/app";
        }
        model.addAttribute("canSignIn", users.canSignIn());
        return "login";
    }

    @PostMapping("/login")
    public String login(@RequestParam String username, @RequestParam String password, HttpServletRequest request) {
        Optional<String> user = users.signIn(username, password);
        loginRecords.signIn(request, username, user.isPresent());
        if (user.isEmpty()) {
            return "redirect:/app/login?failed";
        }
        // A new session for every sign-in, so nothing carries over from the previous user
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute(USER, user.get());
        session.setAttribute(ORDERS, List.<Order>of());
        return "redirect:/app";
    }

    @PostMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return "redirect:/app/login?signedout";
    }

    // --- Normal pages ---

    @GetMapping("/products")
    public String products(Model model) {
        model.addAttribute("products", PRODUCTS);
        return "products";
    }

    @GetMapping("/orders")
    public String orders(@SessionAttribute(ORDERS) List<Order> orders, Model model) {
        model.addAttribute("orders", orders);
        return "orders";
    }

    @PostMapping("/orders")
    public String order(@RequestParam String product, HttpSession session,
                        @SessionAttribute(ORDERS) List<Order> orders) {
        Product bought = PRODUCTS.stream().filter(p -> p.id().equals(product)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown product"));
        String number = Long.toString(System.currentTimeMillis(), 36).toUpperCase();
        List<Order> updated = new ArrayList<>(orders);
        updated.add(0, new Order(number, bought.name(), bought.price(),
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))));
        session.setAttribute(ORDERS, List.copyOf(updated.subList(0, Math.min(updated.size(), MAX_ORDERS))));
        logger.info("[ORDER] Order {} placed: {} for RM {}", number, bought.name(), bought.price());
        return "redirect:/app/orders?placed";
    }

    // --- Simulations ---

    /** Always takes three seconds, to show a slow page next to the fast ones. */
    @GetMapping("/search")
    public String slowSearch(@RequestParam(defaultValue = "") String q, Model model) throws InterruptedException {
        String query = q.trim().toLowerCase();
        if (!query.isEmpty()) {
            Thread.sleep(SEARCH_DELAY_MS);
            model.addAttribute("results",
                PRODUCTS.stream().filter(p -> p.name().toLowerCase().contains(query)).toList());
        }
        model.addAttribute("q", q);
        return "search";
    }

    /** Always divides by zero, so the page fails with HTTP 500 in the same way as GET /error. */
    @GetMapping("/report")
    public String salesReport(Model model) {
        int revenue = PRODUCTS.stream().mapToInt(Product::price).sum();
        int daysWithSales = 0;
        try {
            model.addAttribute("averagePerDay", revenue / daysWithSales);
        } catch (ArithmeticException e) {
            logger.error("[REPORT] Divide by zero exception in the sales report! Message: {}", e.getMessage(), e);
            // Not handled, so that OneAgent sees a failed request
            throw e;
        }
        return "home";
    }

    // --- Impossible Travel login records ---

    @GetMapping("/settings")
    public String settings(Model model) {
        model.addAttribute("recordsOn", loginRecords.isEnabled());
        return "settings";
    }

    @PostMapping("/settings/login-records")
    public String switchLoginRecords(@RequestParam boolean enabled) {
        loginRecords.setEnabled(enabled);
        return "redirect:/app/settings";
    }

    @PostMapping("/settings/sample-trip")
    public String sampleTrip(@SessionAttribute(USER) String user) {
        return loginRecords.sampleTrip(user) ? "redirect:/app/settings?trip" : "redirect:/app/settings";
    }
}
