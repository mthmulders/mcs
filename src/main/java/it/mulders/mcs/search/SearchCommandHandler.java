package it.mulders.mcs.search;

import static it.mulders.mcs.Constants.MAX_LIMIT;

import it.mulders.mcs.clipboard.Clipboard;
import it.mulders.mcs.common.McsRuntimeException;
import it.mulders.mcs.common.Result;
import it.mulders.mcs.printer.ClipboardOutputPrinter;
import it.mulders.mcs.printer.DelegatingOutputPrinter;
import it.mulders.mcs.printer.OutputFactory;
import it.mulders.mcs.search.artifact.SearchClient;
import it.mulders.mcs.search.artifact.SearchQuery;
import it.mulders.mcs.search.artifact.SearchResponse;
import it.mulders.mcs.search.vulnerability.ComponentReportClient;
import it.mulders.mcs.search.vulnerability.ComponentReportResponse.ComponentReport;
import jakarta.inject.Inject;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.stream.Stream;

public class SearchCommandHandler {
    private final Clipboard clipboard;
    private final OutputFactory outputFactory;
    private final SearchClient searchClient;
    private final ComponentReportClient reportClient;

    @Inject
    public SearchCommandHandler(
            final Clipboard clipboard,
            final ComponentReportClient reportClient,
            final OutputFactory outputFactory,
            final SearchClient searchClient) {
        this.clipboard = clipboard;
        this.outputFactory = outputFactory;
        this.reportClient = reportClient;
        this.searchClient = searchClient;
    }

    public void search(
            final SearchQuery query,
            final String outputFormat,
            final boolean reportVulnerabilities,
            final boolean copy) {
        runSearch(query, response -> {
            if (reportVulnerabilities) {
                processResponse(query, response);
            }
            printResponse(query, response, outputFormat, reportVulnerabilities, copy);
        });
    }

    public void searchQuiet(final SearchQuery query, final String outputFormat, final boolean copy) {
        runSearch(query, response -> {
            var printer = outputFactory.findCoordinatePrinter(outputFormat);
            var snippets = Arrays.stream(response.docs())
                    .map(printer::provideCoordinates)
                    .map(String::stripIndent)
                    .toList();
            System.out.print(String.join(System.lineSeparator(), snippets));

            if (copy && response.numFound() == 1 && !snippets.isEmpty()) {
                System.err.println(
                        clipboard.copy(snippets.getFirst())
                                ? "Snippet copied to clipboard."
                                : "Could not copy to clipboard.");
            }
        });
    }

    private void runSearch(final SearchQuery query, final Consumer<SearchResponse.Response> onSuccess) {
        performSearch(query)
                .map(response -> performAdditionalSearch(query, response))
                .ifPresentOrElse(onSuccess, failure -> {
                    throw new McsRuntimeException(failure);
                });
    }

    private SearchResponse.Response performAdditionalSearch(
            final SearchQuery query, final SearchResponse.Response previousResponse) {
        var lastItemFoundIndex = previousResponse.docs().length;
        var enoughItemsForUserLimit = lastItemFoundIndex >= query.searchLimit();
        var allItemsReceived = lastItemFoundIndex == previousResponse.numFound();
        if (enoughItemsForUserLimit || allItemsReceived) {
            return previousResponse;
        }
        var remainingItems = query.searchLimit() - lastItemFoundIndex;
        var remainingLimit = Math.min(remainingItems, MAX_LIMIT);
        var updatedQuery = query.toBuilder()
                .withStart(lastItemFoundIndex)
                .withLimit(remainingLimit)
                .build();

        return performSearch(updatedQuery)
                .map(response -> combineResponses(previousResponse, response))
                .map(response -> performAdditionalSearch(query, response))
                .value();
    }

    private SearchResponse.Response combineResponses(
            SearchResponse.Response response1, SearchResponse.Response response2) {
        var docs = new SearchResponse.Response.Doc[response1.docs().length + response2.docs().length];
        System.arraycopy(response1.docs(), 0, docs, 0, response1.docs().length);
        System.arraycopy(response2.docs(), 0, docs, response1.docs().length, response2.docs().length);
        return new SearchResponse.Response(response1.numFound(), response2.start(), docs);
    }

    private Result<SearchResponse.Response> performSearch(final SearchQuery query) {
        return searchClient.search(query).map(SearchResponse::response);
    }

    private void processResponse(final SearchQuery query, final SearchResponse.Response searchResponse) {
        reportClient
                .search(searchResponse.docs())
                .ifPresentOrElse(
                        componentResponse ->
                                assignComponentReports(componentResponse.componentReports(), searchResponse.docs()),
                        failure -> {
                            throw new McsRuntimeException(failure);
                        });
    }

    private void assignComponentReports(
            final ComponentReport[] componentReports, final SearchResponse.Response.Doc[] docs) {
        Stream.of(componentReports)
                .forEach(componentReport -> reportClient.assignComponentReport(componentReport, docs));
    }

    private void printResponse(
            final SearchQuery query,
            final SearchResponse.Response response,
            final String outputFormat,
            final boolean showVulnerabilities,
            final boolean copy) {
        var outputPrinter = outputFactory.findOutputPrinter(outputFormat);
        var coordinateOutput = new ClipboardOutputPrinter(outputPrinter, clipboard, copy);
        var printer = new DelegatingOutputPrinter(coordinateOutput, showVulnerabilities);
        printer.print(query, response, System.out);
    }
}
