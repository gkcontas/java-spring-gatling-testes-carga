package reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class HtmlReportParserTest {

    private static String sample() throws IOException {
        try (InputStream in = HtmlReportParserTest.class.getResourceAsStream("/sample-index.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsEveryRowOfARealGatlingReport() throws IOException {
        RunSummary summary = HtmlReportParser.parse("loadsimulation", "loadsimulation-1", sample());

        assertThat(summary.requests()).extracting(RunSummary.RequestStats::name)
                .containsExactly("All Requests", "history", "place order");

        RunSummary.RequestStats all = summary.request("All Requests");
        assertThat(all.total()).isEqualTo(500);
        assertThat(all.ok()).isEqualTo(500);
        assertThat(all.ko()).isZero();
        assertThat(all.rps()).isEqualTo(45.45);
        assertThat(all.p50()).isEqualTo(43);
        assertThat(all.p95()).isEqualTo(920);
        assertThat(all.p99()).isEqualTo(1087);
        assertThat(all.max()).isEqualTo(1675);

        RunSummary.RequestStats history = summary.request("history");
        assertThat(history.total()).isEqualTo(448);
        assertThat(history.p95()).isEqualTo(924);
    }

    @Test
    void thousandsSeparatorsAndDashesAreNumbers() {
        String row = """
                <span class="ellipsed-name">big</span></span></a></div></td>
                  <td class="value total col-2">12,345</td>
                  <td class="value ok col-3">12,300</td>
                  <td class="value ko col-4">45</td>
                  <td class="value ko col-5">0.36</td>
                  <td class="value total col-6">1,234.5</td>
                  <td class="value total col-7">-</td>
                  <td class="value total col-8">10</td>
                  <td class="value total col-9">20</td>
                  <td class="value total col-10">1,500</td>
                  <td class="value total col-11">2,000</td>
                  <td class="value total col-12">60,000</td>
                  <td class="value total col-13">99</td>
                  <td class="value total col-14">5</td>
                </tr>
                """;

        RunSummary.RequestStats stats = HtmlReportParser.parse("s", "s-1", row).requests().get(0);

        assertThat(stats.total()).isEqualTo(12_345);
        assertThat(stats.ko()).isEqualTo(45);
        assertThat(stats.rps()).isEqualTo(1_234.5);
        assertThat(stats.min()).isZero();
        assertThat(stats.p95()).isEqualTo(1_500);
        assertThat(stats.max()).isEqualTo(60_000);
    }

    @Test
    void aChangedReportFormatFailsLoudly() {
        String truncated = """
                <span class="ellipsed-name">history</span>
                  <td class="value total col-2">10</td>
                </tr>
                """;

        assertThatThrownBy(() -> HtmlReportParser.parse("s", "s-1", truncated))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("did the report format change");
        assertThatThrownBy(() -> HtmlReportParser.parse("s", "s-1", "<html></html>"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no statistics table");
    }
}
