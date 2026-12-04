package com.twincheck;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twincheck.contract.ContractDiffReport;
import com.twincheck.contract.ContractDiffService;
import org.springframework.stereotype.Component;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;

@Component
@Command(name = "contract-diff", description = "Compare two OpenAPI/contract specs and write an evidence-based diff report")
public final class ContractDiffCommand implements Callable<Integer> {
    @Option(names = "--old", required = true, description = "Old OpenAPI spec (JSON/YAML)")
    private Path oldSpec;

    @Option(names = "--new", required = true, description = "New OpenAPI spec (JSON/YAML)")
    private Path newSpec;

    @Option(names = "--out", description = "Output directory (default: ./reports/contract-diff)")
    private Path outDir;

    private final ContractDiffService service;
    private final ObjectMapper mapper;

    public ContractDiffCommand(ContractDiffService service, ObjectMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public Integer call() throws Exception {
        ContractDiffReport report = service.diff(oldSpec, newSpec);
        Path dir = (outDir == null ? Path.of("reports", "contract-diff") : outDir).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        mapper.writerWithDefaultPrettyPrinter().writeValue(dir.resolve("contract-diff.json").toFile(), report);
        Files.writeString(dir.resolve("contract-diff.html"), html(report));
        System.out.println("Contract diff written: " + dir);
        System.out.println("Changes: total=" + report.getSummary().getTotal()
                + ", added=" + report.getSummary().getAdded()
                + ", removed=" + report.getSummary().getRemoved()
                + ", modified=" + report.getSummary().getModified()
                + ", breaking=" + report.getSummary().getBreaking());
        return report.getSummary().getBreaking() > 0 ? 2 : 0;
    }

    private String html(ContractDiffReport r) {
        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html><head><meta charset='UTF-8'><title>TwinCheck Contract Diff</title>")
                .append("<style>body{font-family:system-ui,sans-serif;margin:24px;color:#222}table{border-collapse:collapse;width:100%;margin:8px 0 20px}th,td{border:1px solid #ccc;padding:6px;text-align:left;vertical-align:top}pre{white-space:pre-wrap}.bad{background:#fff0f0}</style></head><body>");
        h.append("<h1>TwinCheck Contract Diff</h1>");
        h.append("<p><b>Old:</b> ").append(esc(r.getOldSpec())).append("<br><b>New:</b> ").append(esc(r.getNewSpec())).append("</p>");
        h.append("<h2>Summary</h2><table><tr><th>Total</th><th>Added</th><th>Removed</th><th>Modified</th><th>Breaking</th></tr><tr><td>")
                .append(r.getSummary().getTotal()).append("</td><td>").append(r.getSummary().getAdded()).append("</td><td>")
                .append(r.getSummary().getRemoved()).append("</td><td>").append(r.getSummary().getModified()).append("</td><td>")
                .append(r.getSummary().getBreaking()).append("</td></tr></table>");
        h.append("<h2>Changes</h2>");
        if (r.getEndpointChanges() == null || r.getEndpointChanges().isEmpty()) {
            h.append("<p>No contract changes detected.</p>");
        } else {
            h.append("<table><tr><th>ID</th><th>Type</th><th>Breaking</th><th>Method</th><th>Path</th><th>Category</th><th>Detail</th><th>Old</th><th>New</th></tr>");
            for (ContractDiffReport.EndpointChange c : r.getEndpointChanges()) {
                h.append("<tr class='").append(c.isBreaking() ? "bad" : "").append("'><td>").append(esc(c.getId()))
                        .append("</td><td>").append(esc(c.getChangeType())).append("</td><td>").append(c.isBreaking() ? "YES" : "no")
                        .append("</td><td>").append(esc(c.getMethod())).append("</td><td>").append(esc(c.getPath()))
                        .append("</td><td>").append(esc(c.getCategory())).append("</td><td>").append(esc(c.getDetail()))
                        .append("</td><td><pre>").append(esc(c.getOldValue())).append("</pre></td><td><pre>")
                        .append(esc(c.getNewValue())).append("</pre></td></tr>");
            }
            h.append("</table>");
        }
        h.append("<h2>Limitations</h2><ul>");
        for (String l : r.getLimitations() == null ? java.util.List.<String>of() : r.getLimitations()) h.append("<li>").append(esc(l)).append("</li>");
        h.append("</ul></body></html>");
        return h.toString();
    }

    private String esc(String v) {
        if (v == null) return "";
        return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
