import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Usage: packsync.jar MODLIST MODS_DIR client|server
 *
 * On a client the mod list is first refreshed from the pack repository; if that fails, the local copy is used.
 * A server always uses its local list, so that it changes only when its admin updates it.
 */
public class PackSync {
    static final String BASE = System.getProperty("packsync.base",
            "https://raw.githubusercontent.com/Strek0za/techno-magic-pack/main/");
    /** Mods are accepted only from these hosts, whatever the list says. */
    static final Set<String> MOD_HOSTS = Set.of("cdn.modrinth.com", "edge.forgecdn.net", "mediafilez.forgecdn.net");
    static final String SAFE_NAME = "[A-Za-z0-9][A-Za-z0-9._+\\- ]*";

    record Mod(String side, String file, String sha, String url) {}

    static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .proxy(ProxySelector.getDefault()).connectTimeout(Duration.ofSeconds(10)).build();

    static String sha(Path p) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-512");
        try (InputStream in = Files.newInputStream(p)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) {
                md.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    static HttpRequest request(String url, Duration timeout) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(timeout).header("User-Agent", "packsync/2.0").build();
    }

    static List<String> fetchLines(String name) throws Exception {
        HttpResponse<String> r = HTTP.send(request(BASE + name, Duration.ofSeconds(20)), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) {
            throw new IOException("HTTP " + r.statusCode());
        }
        return r.body().lines().toList();
    }

    /** Refuses the whole list if a line is damaged, so that half a list can never delete mods. */
    static List<Mod> parse(List<String> lines) throws IOException {
        List<Mod> mods = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\\|");
            if (f.length < 4 || !Set.of("both", "client", "server").contains(f[0]) || !f[1].matches(SAFE_NAME)
                    || !f[1].endsWith(".jar") || !f[2].matches("[0-9a-f]{128}")) {
                throw new IOException("bad line: " + line);
            }
            URI u = URI.create(f[3]);
            if (!"https".equals(u.getScheme()) || !MOD_HOSTS.contains(u.getHost())) {
                throw new IOException("host is not allowed: " + f[3]);
            }
            mods.add(new Mod(f[0], f[1], f[2], f[3]));
        }
        if (mods.isEmpty()) {
            throw new IOException("the list is empty");
        }
        return mods;
    }

    static void download(String url, Path target, String sha) throws Exception {
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            HttpResponse<Path> r = HTTP.send(request(url, Duration.ofMinutes(10)), HttpResponse.BodyHandlers.ofFile(part));
            if (r.statusCode() != 200) {
                throw new IOException("HTTP " + r.statusCode());
            }
            if (!sha(part).equals(sha)) {
                throw new IOException("checksum mismatch");
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    static String syncMod(Path dir, Mod m) {
        Path target = dir.resolve(m.file());
        String error = "";
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                if (Files.exists(target) && sha(target).equals(m.sha())) {
                    return null;
                }
                download(m.url(), target, m.sha());
                System.out.println("+ " + m.file());
                return null;
            } catch (Exception e) {
                error = e.toString();
            }
        }
        return m.file() + "  " + m.url() + "  " + error;
    }

    /** Small settings files. A file that the player changed is left alone. */
    static void syncSettings(Path root, Path state) {
        try {
            Map<String, String> installed = new TreeMap<>();
            if (Files.exists(state)) {
                for (String line : Files.readAllLines(state)) {
                    String[] f = line.split("\\|");
                    if (f.length == 2) {
                        installed.put(f[0], f[1]);
                    }
                }
            }
            for (String line : fetchLines("files.txt")) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\\|");
                if (f.length != 2 || !f[0].matches("config(/" + SAFE_NAME + ")+")
                        || !f[0].matches(".*\\.(json|json5|toml|cfg|txt)")) {
                    throw new IOException("bad line: " + line);
                }
                Path target = root.resolve(f[0]);
                String current = Files.exists(target) ? sha(target) : null;
                if (f[1].equals(current)) {
                    installed.put(f[0], f[1]);
                } else if (current == null || current.equals(installed.get(f[0]))) {
                    Files.createDirectories(target.getParent());
                    download(BASE + "files/" + f[0].replace(" ", "%20"), target, f[1]);
                    installed.put(f[0], f[1]);
                    System.out.println("+ " + f[0]);
                }
            }
            Files.write(state, installed.entrySet().stream().map(e -> e.getKey() + "|" + e.getValue()).toList());
        } catch (Exception e) {
            System.out.println("Settings were not updated: " + e.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        Path list = Paths.get(args[0]);
        Path dir = Paths.get(args[1]);
        String side = args[2];
        Path marker = dir.resolve(".packsync");
        Files.createDirectories(dir);

        List<Mod> all = null;
        List<String> remote = null;
        if (side.equals("client")) {
            try {
                remote = fetchLines("modlist.txt");
                all = parse(remote);
                System.out.println("Mod list: latest");
            } catch (Exception e) {
                remote = null;
                System.out.println("Mod list: local copy, the latest is not available (" + e + ")");
            }
        }
        if (all == null) {
            all = parse(Files.readAllLines(list));
        }
        List<Mod> wanted = all.stream().filter(m -> m.side().equals("both") || m.side().equals(side)).toList();

        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<String>> jobs = new ArrayList<>();
        for (Mod m : wanted) {
            jobs.add(pool.submit(() -> syncMod(dir, m)));
        }
        List<String> failed = new ArrayList<>();
        for (Future<String> job : jobs) {
            if (job.get() != null) {
                failed.add(job.get());
            }
        }
        pool.shutdown();

        Set<String> names = new TreeSet<>();
        wanted.forEach(m -> names.add(m.file()));
        Set<String> managed = new TreeSet<>(names);
        if (Files.exists(marker)) {
            for (String old : Files.readAllLines(marker)) {
                if (old.isBlank() || names.contains(old)) {
                    continue;
                }
                if (!failed.isEmpty() || !old.matches(SAFE_NAME)) {
                    managed.add(old);
                } else if (Files.deleteIfExists(dir.resolve(old))) {
                    System.out.println("- " + old);
                }
            }
        }
        Files.write(marker, managed);
        if (!failed.isEmpty()) {
            System.err.println("FAILED to download:");
            failed.forEach(f -> System.err.println("  " + f));
            System.exit(1);
        }
        if (remote != null) {
            Files.write(list, remote);
            syncSettings(dir.toAbsolutePath().normalize().getParent(), list.resolveSibling("files.state"));
        }
        System.out.println("Mods are ready: " + wanted.size());
    }
}
