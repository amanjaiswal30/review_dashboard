package dev.reviewlens.plugins.source.demo;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.PluginFactory;
import dev.reviewlens.core.port.SourceConnector;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code type: demo}
 *
 * <pre>
 * - id: demo
 *   type: demo
 *   days: 180          # history length
 *   prsPerWeek: 14     # per repo
 *   seed: 42
 * </pre>
 */
public final class DemoSourceFactory implements PluginFactory<SourceConnector> {

    private static final String[] JAVA_FILES = {
            "src/main/java/acme/payments/PaymentService.java", "src/main/java/acme/payments/RefundController.java",
            "src/main/java/acme/payments/LedgerRepository.java", "src/main/java/acme/payments/RetryPolicy.java",
            "src/main/java/acme/payments/CurrencyConverter.java", "src/main/java/acme/payments/WebhookHandler.java",
            "src/main/java/acme/payments/FraudCheck.java", "src/main/resources/application.yml"};
    private static final String[] JAVA_SYMBOLS = {"account", "refund", "ledgerEntry", "retryBudget", "rate", "webhook", "riskScore"};
    private static final String[] TS_FILES = {
            "src/api/client.ts", "src/pages/Checkout.tsx", "src/hooks/useCart.ts", "src/utils/money.ts",
            "src/auth/session.ts", "src/components/OrderTable.tsx", "src/pages/Settings.tsx"};
    private static final String[] TS_SYMBOLS = {"session", "cart", "total", "order", "token", "user", "locale"};

    @Override
    public String type() {
        return "demo";
    }

    @Override
    public Class<SourceConnector> port() {
        return SourceConnector.class;
    }

    @Override
    public SourceConnector create(PluginConfig config) {
        int days = config.integer("days", 180);
        int perWeek = config.integer("prsPerWeek", 14);
        long seed = config.integer("seed", 42);
        if (days < 7 || days > 730) {
            throw config.error("'days' must be between 7 and 730");
        }
        Instant now = DemoSource.anchor();
        Map<String, DemoData> repos = new LinkedHashMap<>();
        RepoRef payments = new RepoRef(config.id(), "acme/payments-service");
        RepoRef web = new RepoRef(config.id(), "acme/web-app");
        repos.put(payments.fullName(), new DemoData(payments, JAVA_FILES, JAVA_SYMBOLS, now, days, perWeek, seed));
        repos.put(web.fullName(), new DemoData(web, TS_FILES, TS_SYMBOLS, now, days, Math.max(1, perWeek * 2 / 3), seed + 1));
        return new DemoSource(config.id(), repos);
    }
}
