package reports;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts the statistics table from a Gatling HTML report (index.html). */
public final class HtmlReportParser {

    private static final Pattern ROW = Pattern.compile(
            "class=\"ellipsed-name\">(?<name>[^<]*)</span>(?<cells>.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile(
            "<td class=\"value [a-z]+ col-(?<col>\\d+)\">(?<value>[^<]*)</td>");
    private static final int COLUMNS = 13;

    private HtmlReportParser() {
    }

    public static RunSummary parse(Path reportDir) throws IOException {
        Path index = reportDir.resolve("index.html");
        if (!Files.isRegularFile(index)) {
            throw new IllegalArgumentException("not a Gatling report: " + index + " does not exist");
        }
        String run = reportDir.getFileName().toString();
        String simulation = run.replaceFirst("-\\d+$", "");
        return parse(simulation, run, Files.readString(index));
    }

    static RunSummary parse(String simulation, String run, String html) {
        List<RunSummary.RequestStats> requests = new ArrayList<>();
        Matcher row = ROW.matcher(html);
        while (row.find()) {
            String[] values = new String[COLUMNS + 2];
            Matcher cell = CELL.matcher(row.group("cells"));
            int found = 0;
            while (cell.find()) {
                int col = Integer.parseInt(cell.group("col"));
                if (col >= 2 && col <= COLUMNS + 1) {
                    values[col] = cell.group("value").trim();
                    found++;
                }
            }
            if (found < COLUMNS) {
                throw new IllegalStateException("unexpected statistics row for '" + row.group("name")
                        + "': " + found + " cells, expected " + COLUMNS + " - did the report format change?");
            }
            requests.add(new RunSummary.RequestStats(
                    unescape(row.group("name").trim()),
                    number(values[2]), number(values[3]), number(values[4]),
                    decimal(values[6]),
                    number(values[7]), number(values[8]), number(values[9]), number(values[10]),
                    number(values[11]), number(values[12]), number(values[13])));
        }
        if (requests.isEmpty()) {
            throw new IllegalStateException("no statistics table found in the report");
        }
        return new RunSummary(simulation, run, requests);
    }

    /** Gatling prints "-" for zero and thousands separators for large values. */
    private static long number(String value) {
        String clean = value.replace(",", "");
        return clean.equals("-") || clean.isEmpty() ? 0 : Math.round(Double.parseDouble(clean));
    }

    private static double decimal(String value) {
        String clean = value.replace(",", "");
        return clean.equals("-") || clean.isEmpty() ? 0 : Double.parseDouble(clean);
    }

    private static String unescape(String name) {
        return name.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'");
    }
}
