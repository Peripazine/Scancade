import com.android.apksig.ApkSigner;

import java.io.Console;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.UnrecoverableKeyException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Signs a release: the phone app, and latest.json, which says how large each file is, what its SHA-256 is, and what is
 * new. Both apps install only updates that this vouches for. The password is asked for once and kept nowhere.
 *
 *   java -cp <Android SDK>/build-tools/35.0.0/lib/apksigner.jar SignRelease.java
 *     ks=<scancade-release.jks> aligned=<zipaligned, unsigned APK> dist=<folder> release=v0.14.0 android=0.14.0 desktop=0.9.0
 *
 * The folder must hold the finished Scancade-Windows-Setup-0.9.0.exe and Scancade-Windows-Portable-0.9.0.zip.
 * Scancade-Android-0.14.0.apk and latest.json are written to it. So is a copy of each file without the version in its
 * name: Scancade before 0.41.0 on Android and 0.31.0 on Windows looks for those when it updates itself.
 */
public class SignRelease {
    private static final String APK = "Scancade-Android.apk";
    private static final String SETUP = "Scancade-Windows-Setup.exe";
    private static final String PORTABLE = "Scancade-Windows-Portable.zip";

    public static void main(String[] args) throws Exception {
        Map<String, String> given = new HashMap<>();
        for (String arg : args) {
            int equals = arg.indexOf('=');
            if (equals < 0) stop("I don't understand \"" + arg + "\".");
            given.put(arg.substring(0, equals), arg.substring(equals + 1));
        }
        for (String name : List.of("ks", "aligned", "dist", "release", "android", "desktop")) {
            if (!given.containsKey(name)) stop(name + "= is missing.");
        }
        for (String version : List.of(given.get("release").replaceFirst("^v", ""), given.get("android"), given.get("desktop"))) {
            if (!version.matches("\\d+(\\.\\d+){1,3}")) stop("\"" + version + "\" is not a version.");
        }
        if (!given.get("release").startsWith("v")) stop("The release must look like v0.14.0.");
        Path dist = Paths.get(given.get("dist"));
        Path apk = dist.resolve(named(APK, given.get("android")));
        Path setup = dist.resolve(named(SETUP, given.get("desktop")));
        Path portable = dist.resolve(named(PORTABLE, given.get("desktop")));
        for (Path file : List.of(setup, portable)) if (!Files.isRegularFile(file)) stop(file + " is missing.");

        String news = "{\"android\":" + json(news("ScancadeAndroid/app/src/main/assets/whats-new.txt", given.get("android")))
            + ",\"desktop\":" + json(news("ScancadeDesktop/src/main/resources/whats-new.txt", given.get("desktop"))) + "}";

        KeyStore store = open(given.get("ks"), given.get("test-password"));
        String alias = store.aliases().nextElement();
        X509Certificate certificate = (X509Certificate) store.getCertificate(alias);
        String knownToTheApps = given.getOrDefault("test-key", keyInTheApps());
        if (!knownToTheApps.equals(Base64.getEncoder().encodeToString(certificate.getPublicKey().getEncoded()))) {
            stop("This is not the key the apps check updates with (RELEASE_KEY in UpdateDownload.kt).");
        }

        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("scancade", key, List.of(certificate)).build();
        new ApkSigner.Builder(List.of(signer))
            .setInputApk(new File(given.get("aligned")))
            .setOutputApk(apk.toFile())
            .setV4SigningEnabled(false)
            .build()
            .sign();
        Files.copy(apk, dist.resolve(APK), StandardCopyOption.REPLACE_EXISTING);
        Files.copy(setup, dist.resolve(SETUP), StandardCopyOption.REPLACE_EXISTING);
        Files.copy(portable, dist.resolve(PORTABLE), StandardCopyOption.REPLACE_EXISTING);

        String text = "{\"release\":\"" + given.get("release") + "\",\"android\":\"" + given.get("android") + "\",\"desktop\":\"" + given.get("desktop")
            + "\",\"files\":{" + about(apk) + "," + about(setup) + "," + about(dist.resolve(APK)) + "," + about(dist.resolve(SETUP)) + "},\"news\":" + news + "}";
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(key);
        signature.update(text.getBytes("UTF-8"));
        // Versions before 0.14.0 and 0.9.0 read only the first two.
        String latest = "{\n  \"android\": \"" + given.get("android") + "\",\n  \"desktop\": \"" + given.get("desktop")
            + "\",\n  \"signed\": " + json(text) + ",\n  \"signature\": \"" + Base64.getEncoder().encodeToString(signature.sign()) + "\"\n}\n";
        // The apps read no more than 64 KB. Take out the oldest news if this gets near it.
        if (latest.length() > 40_000) stop("latest.json would be too long. Shorten the two whats-new.txt.");
        Files.write(dist.resolve("latest.json"), latest.getBytes("UTF-8"));
        System.out.println();
        System.out.println("Signed " + apk.getFileName() + " and latest.json for " + given.get("release") + ".");
    }

    /** The same as Updates.named in the apps. */
    private static String named(String file, String version) {
        int dot = file.lastIndexOf('.');
        return file.substring(0, dot) + "-" + version + file.substring(dot);
    }

    private static PrivateKey key;

    /** Opens the key file and takes the key out of it, asking again when the password was mistyped. */
    private static KeyStore open(String file, String testPassword) throws Exception {
        Console console = System.console();
        if (testPassword == null && console == null) stop("Start this in a terminal: the password must be typed.");
        for (int attempt = 1; ; attempt++) {
            char[] password = testPassword != null ? testPassword.toCharArray() : console.readPassword("Keystore password (nothing shows as you type): ");
            if (password == null) stop("Not signed.");
            try (InputStream input = Files.newInputStream(Paths.get(file))) {
                KeyStore store = KeyStore.getInstance(new File(file), password);
                key = (PrivateKey) store.getKey(store.aliases().nextElement(), password);
                return store;
            } catch (IOException e) {
                if (!(e.getCause() instanceof UnrecoverableKeyException)) throw e;
                if (testPassword != null || attempt == 3) stop("That is not the password. Not signed.");
                System.out.println("That is not the password. Try again.");
            } finally {
                Arrays.fill(password, ' ');
            }
        }
    }

    private static String about(Path file) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] bytes = new byte[65536];
            for (int n; (n = input.read(bytes)) >= 0; ) hash.update(bytes, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : hash.digest()) hex.append(String.format("%02x", b));
        return "\"" + file.getFileName() + "\":{\"size\":" + Files.size(file) + ",\"sha256\":\"" + hex + "\"}";
    }

    /** The news of the five latest versions of an app. Its whats-new.txt must begin with the version that is being released. */
    private static String news(String file, String version) throws IOException {
        Path source = Paths.get(file);
        if (!Files.isRegularFile(source)) stop("Start this in the folder of the repository.");
        String text = Files.readString(source).replace("\r\n", "\n").trim();
        if (!text.startsWith(version + "\n- ")) stop(file + " doesn't begin with the news of " + version + ".");
        Matcher begins = Pattern.compile("(?m)^\\d+(\\.\\d+)+$").matcher(text);
        for (int versions = 0; begins.find(); versions++) if (versions == 5) return text.substring(0, begins.start()).trim();
        return text;
    }

    /** The text in quotes, as JSON wants it. Everything outside ASCII is written as a number, so it can't be misread. */
    private static String json(String text) {
        StringBuilder all = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') all.append('\\').append(c);
            else if (c == '\n') all.append("\\n");
            else if (c < ' ' || c > '~') all.append(String.format("\\u%04x", (int) c));
            else all.append(c);
        }
        return all.append('"').toString();
    }

    /** RELEASE_KEY as it stands in the source code of the apps, from the folder of the repository. */
    private static String keyInTheApps() throws IOException {
        Path source = Paths.get("ScancadeAndroid/app/src/main/java/com/scancade/scanner/update/UpdateDownload.kt");
        if (!Files.isRegularFile(source)) stop("Start this in the folder of the repository.");
        String text = Files.readString(source);
        Matcher piece = Pattern.compile("\"([A-Za-z0-9+/=]+)\"").matcher(text.substring(text.indexOf("RELEASE_KEY =")));
        StringBuilder all = new StringBuilder();
        while (piece.find()) all.append(piece.group(1));
        return all.toString();
    }

    private static void stop(String why) {
        System.out.println(why);
        System.exit(1);
    }
}
