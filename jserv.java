import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * jserv — a static file server in one file.
 *
 *   java jserv.java                 # serve the current directory on :8080
 *   java jserv.java 3000            # a different port
 *   java jserv.java 3000 ~/public   # a different root
 *
 * Needs JDK 11+ (single-file source launch). No dependencies beyond the JDK.
 */
public class jserv {

    static final int DEFAULT_PORT = 8080;

    static Path root;
    static int port;

    public static void main(String[] args) throws Exception {
        port = DEFAULT_PORT;
        root = Path.of(".").toAbsolutePath().normalize();

        for (String a : args) {
            if (a.equals("-h") || a.equals("--help")) {
                System.out.println("usage: java jserv.java [port] [root]");
                return;
            } else if (a.matches("\\d+")) {
                port = Integer.parseInt(a);
            } else {
                root = Path.of(a).toAbsolutePath().normalize();
            }
        }

        if (!Files.isDirectory(root)) {
            System.err.println("jserv: not a directory: " + root);
            System.exit(1);
        }

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", jserv::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        System.out.println("jserv: http://localhost:" + port + "/  ->  " + root);
        System.out.println("jserv: ctrl-c to stop");
    }

    static void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        long t0 = System.nanoTime();

        if (!method.equals("GET") && !method.equals("HEAD")) {
            send(ex, 405, "text/plain; charset=utf-8", "405 method not allowed\n".getBytes(StandardCharsets.UTF_8));
            log(ex, 405, 0, t0);
            return;
        }

        Path target;
        try {
            target = resolve(path);
        } catch (IllegalArgumentException e) {
            send(ex, 400, "text/plain; charset=utf-8", "400 bad path\n".getBytes(StandardCharsets.UTF_8));
            log(ex, 400, 0, t0);
            return;
        }

        if (target == null) {
            send(ex, 404, "text/html; charset=utf-8", notFound(path).getBytes(StandardCharsets.UTF_8));
            log(ex, 404, 0, t0);
            return;
        }

        if (Files.isDirectory(target)) {
            Path index = target.resolve("index.html");
            if (Files.isRegularFile(index)) {
                target = index;
            } else {
                byte[] html = listing(target, path).getBytes(StandardCharsets.UTF_8);
                send(ex, 200, "text/html; charset=utf-8", html);
                log(ex, 200, html.length, t0);
                return;
            }
        }

        byte[] body = Files.readAllBytes(target);
        send(ex, 200, mime(target.getFileName().toString()), body);
        log(ex, 200, body.length, t0);
    }

    /** Turn a URL path into a file inside root, or null when it does not exist. */
    static Path resolve(String urlPath) {
        String p = urlPath;
        try {
            p = java.net.URLDecoder.decode(urlPath, StandardCharsets.UTF_8);
        } catch (Exception ignored) { }

        Path p2 = root.resolve(p.startsWith("/") ? p.substring(1) : p).normalize();
        if (!p2.startsWith(root)) throw new IllegalArgumentException("escapes root");
        if (!Files.exists(p2)) return null;
        return p2;
    }

    static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        if (ex.getRequestMethod().equals("HEAD")) {
            ex.sendResponseHeaders(code, -1);
        } else {
            ex.sendResponseHeaders(code, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
        ex.close();
    }

    static String mime(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html; charset=utf-8";
        if (n.endsWith(".css")) return "text/css; charset=utf-8";
        if (n.endsWith(".js") || n.endsWith(".mjs")) return "text/javascript; charset=utf-8";
        if (n.endsWith(".json")) return "application/json; charset=utf-8";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".ico")) return "image/x-icon";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".woff")) return "font/woff";
        if (n.endsWith(".txt") || n.endsWith(".md")) return "text/plain; charset=utf-8";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".pdf")) return "application/pdf";
        return "application/octet-stream";
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    static String listing(Path dir, String urlPath) throws IOException {
        String shown = urlPath.endsWith("/") ? urlPath : urlPath + "/";
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset=utf-8>");
        sb.append("<meta name=viewport content='width=device-width,initial-scale=1'>");
        sb.append("<title>index of ").append(escape(shown)).append("</title>");
        sb.append("<style>body{font-family:'Courier New',monospace;background:#fff;color:#000;margin:24px;line-height:1.5}")
          .append("a{color:#00c}h1{font-size:16px;font-weight:normal}td{padding:0 18px 0 0}")
          .append("</style></head><body>");
        sb.append("<h1>index of ").append(escape(shown)).append("</h1><hr><table>");

        if (!dir.equals(root)) {
            sb.append("<tr><td><a href=\"../\">../</a></td><td></td></tr>");
        }

        try (Stream<Path> s = Files.list(dir)) {
            s.sorted(Comparator.comparing((Path p) -> !Files.isDirectory(p))
                    .thenComparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
             .forEach(p -> {
                 String name = p.getFileName().toString();
                 boolean isDir = Files.isDirectory(p);
                 String href = java.net.URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
                 if (isDir) href += "/";
                 String size = "";
                 try {
                     size = isDir ? "&lt;dir&gt;" : human(Files.size(p));
                 } catch (IOException ignored) { }
                 sb.append("<tr><td><a href=\"").append(href).append("\">")
                   .append(escape(name)).append(isDir ? "/" : "").append("</a></td><td>")
                   .append(size).append("</td></tr>");
             });
        }

        sb.append("</table><hr><small>jserv</small></body></html>");
        return sb.toString();
    }

    static String human(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", n / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", n / (1024.0 * 1024.0));
    }

    static String notFound(String path) {
        return "<!DOCTYPE html><html><head><meta charset=utf-8><title>404</title></head>" +
               "<body style=\"font-family:'Courier New',monospace;margin:24px\">" +
               "<h1>404</h1><p>no such file: " + escape(path) + "</p>" +
               "<p><a href=\"/\">back to the index</a></p></body></html>";
    }

    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.systemDefault());

    static void log(HttpExchange ex, int code, long bytes, long t0) {
        double ms = (System.nanoTime() - t0) / 1_000_000.0;
        System.out.printf("%s  %s %s  %d  %d  %.1fms%n",
                STAMP.format(Instant.now()),
                ex.getRequestMethod(),
                ex.getRequestURI().getPath(),
                code, bytes, ms);
    }
}
