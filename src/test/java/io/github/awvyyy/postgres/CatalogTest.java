package io.github.awvyyy.postgres;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);

    @Test
    void rejectsQualifiedOrUnapprovedInputsBeforeDatabaseAccess() {
        var tools = new CatalogTools(new Catalog(db, "shop", "stock"));
        for (String invalid : new String[]{"", "shop.stock", "other", "Stock", "two words", "a".repeat(64)}) {
            assertThat(tools.runReport(invalid)).startsWith("Invalid request");
        }
        assertThat(tools.describeTable("other.orders")).startsWith("Invalid request");
        verifyNoInteractions(db);
    }

    @Test
    void reportsAreOptInAndHaveStableNames() {
        assertThat(new CatalogTools(new Catalog(db, "shop", "")).listReports()).isEqualTo("No reports configured.");
        assertThat(new CatalogTools(new Catalog(db, "shop", " totals,stock,stock")).listReports())
            .isEqualTo("stock\ntotals");
        assertThatIllegalArgumentException().isThrownBy(() -> new Catalog(db, "pg_catalog", ""));
        assertThatIllegalArgumentException().isThrownBy(() -> new Catalog(db, "shop", "public.orders"));
    }
}
