package it.mulders.mcs;

import it.mulders.mcs.dagger.Application;
import it.mulders.mcs.dagger.DaggerApplication;
import java.net.URI;
import java.net.URISyntaxException;
import picocli.CommandLine;

public class App {
    public static void main(final String... args) {
        var components = DaggerApplication.builder()
                .centralHostname("https://central.sonatype.com")
                .build();
        System.exit(doMain(components, args));
    }

    // Visible for testing
    static int doMain(final Application components, final String... originalArgs) {
        var systemPropertyLoader = components.systemPropertyLoader();
        System.setProperties(systemPropertyLoader.getProperties());
        setUpProxy();

        var commandLine = components.commandLine();

        var args = isInvocationWithoutSearchCommand(commandLine, originalArgs)
                ? prependSearchCommandToArgs(originalArgs)
                : originalArgs;

        return commandLine.execute(args);
    }

    private static void setUpProxy() {
        var httpProxy = System.getenv("HTTP_PROXY");
        var httpsProxy = System.getenv("HTTPS_PROXY");

        try {
            if (httpProxy != null && !httpProxy.isEmpty()) {
                final URI uri = new URI(httpProxy);

                System.setProperty("http.proxyHost", uri.getHost());
                System.setProperty("http.proxyPort", Integer.toString(uri.getPort()));
            }

            if (httpsProxy != null && !httpsProxy.isEmpty()) {
                final URI uri = new URI(httpsProxy);
                System.setProperty("https.proxyHost", uri.getHost());
                System.setProperty("https.proxyPort", Integer.toString(uri.getPort()));
            }
        } catch (URISyntaxException e) {
            System.err.printf(
                    "Error while setting up proxy from environment: HTTP_PROXY=[%s], HTTPS_PROXY=[%s]%n",
                    httpProxy, httpsProxy);
        }
    }

    static boolean isInvocationWithoutSearchCommand(CommandLine program, String... args) {
        try {
            program.parseArgs(args);
            return false;
        } catch (CommandLine.ParameterException pe1) {
            try {
                var search = program.parseArgs(prependSearchCommandToArgs(args)).subcommand();
                if (!search.matchedOptionValue("--quiet", false)) {
                    System.out.println("You are enjoying the \"shorthand\" invocation mode,");
                    System.out.println("where you don't have to type `mcs search`.");
                    System.out.println();
                    System.out.println("Starting with MCS 1.0, this mode will no longer be available.");
                }
                return true;
            } catch (CommandLine.ParameterException pe2) {
                return false;
            }
        }
    }

    static String[] prependSearchCommandToArgs(String... originalArgs) {
        var args = new String[originalArgs.length + 1];
        args[0] = "search";
        System.arraycopy(originalArgs, 0, args, 1, originalArgs.length);

        return args;
    }
}
