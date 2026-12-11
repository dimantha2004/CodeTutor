package com.codetutor.github;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Read-only GitHub access through the CodeTutor GitHub App (proposal 6.4, Table 2): file trees and file contents
 * by commit, no clones. Blobs are cached on disk by their SHA, so re-analysis needs no live API call (R10).
 */
@Component
public class GitHubClient {

    private final RestClient http = RestClient.builder()
            .baseUrl("https://api.github.com")
            .defaultHeader("Accept", "application/vnd.github+json")
            .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
            .build();
    private final String appId;
    private final String privateKeyPath;
    private final Path blobCache;
    private final Map<Long, Token> tokens = new ConcurrentHashMap<>();

    public GitHubClient(@Value("${codetutor.github.app-id}") String appId,
                        @Value("${codetutor.github.private-key-path}") String privateKeyPath,
                        @Value("${codetutor.cache-dir}") String cacheDir) {
        this.appId = appId;
        this.privateKeyPath = privateKeyPath;
        this.blobCache = Path.of(cacheDir, "blobs");
    }

    /** All files of a commit, without contents. */
    @Retryable(includes = {HttpServerErrorException.class, ResourceAccessException.class,
            HttpClientErrorException.TooManyRequests.class}, maxRetries = 4, delay = 1000, multiplier = 2)
    public Tree tree(long installationId, String fullName, String commitSha) {
        return http.get().uri("/repos/{owner}/{name}/git/trees/{sha}?recursive=1", repo(fullName, "sha", commitSha))
                .header("Authorization", "Bearer " + installationToken(installationId))
                .retrieve().body(Tree.class);
    }

    /** One file's contents, from the disk cache when it was fetched before. */
    @Retryable(includes = {HttpServerErrorException.class, ResourceAccessException.class,
            HttpClientErrorException.TooManyRequests.class}, maxRetries = 4, delay = 1000, multiplier = 2)
    public byte[] blob(long installationId, String fullName, String blobSha) throws IOException {
        if (!blobSha.matches("[0-9a-f]{40}")) throw new IllegalArgumentException("Bad blob SHA");
        Path cached = blobCache.resolve(blobSha);
        if (Files.exists(cached)) return Files.readAllBytes(cached);
        byte[] content = http.get().uri("/repos/{owner}/{name}/git/blobs/{sha}", repo(fullName, "sha", blobSha))
                .header("Authorization", "Bearer " + installationToken(installationId))
                .accept(MediaType.parseMediaType("application/vnd.github.raw+json"))
                .retrieve().body(byte[].class);
        Files.createDirectories(blobCache);
        Files.write(cached, content == null ? new byte[0] : content);
        return content;
    }

    /**
     * Repositories the signed-in student has given this app access to, read with their own user token,
     * so a student can only ever connect repositories they can see themselves.
     * ponytail: first 100 installations and 100 repositories each; page through if students hit it.
     */
    @Retryable(includes = {HttpServerErrorException.class, ResourceAccessException.class,
            HttpClientErrorException.TooManyRequests.class}, maxRetries = 4, delay = 1000, multiplier = 2)
    public List<AvailableRepo> userRepositories(String userToken) {
        Installations installations = http.get().uri("/user/installations?per_page=100")
                .header("Authorization", "Bearer " + userToken).retrieve().body(Installations.class);
        List<AvailableRepo> result = new java.util.ArrayList<>();
        for (Installations.Installation installation : installations.installations()) {
            InstallationRepos repos = http.get()
                    .uri("/user/installations/{id}/repositories?per_page=100", installation.id())
                    .header("Authorization", "Bearer " + userToken).retrieve().body(InstallationRepos.class);
            for (InstallationRepos.Repo r : repos.repositories()) {
                result.add(new AvailableRepo(installation.id(), r.id(), r.fullName(), r.defaultBranch(), r.language()));
            }
        }
        return result;
    }

    /** Head commit of a branch, so a newly connected repository is analysed straight away. */
    @Retryable(includes = {HttpServerErrorException.class, ResourceAccessException.class,
            HttpClientErrorException.TooManyRequests.class}, maxRetries = 4, delay = 1000, multiplier = 2)
    public HeadCommit headCommit(long installationId, String fullName, String branch) {
        return http.get().uri("/repos/{owner}/{name}/commits/{ref}", repo(fullName, "ref", branch))
                .header("Authorization", "Bearer " + installationToken(installationId))
                .retrieve().body(HeadCommit.class);
    }

    /** URI variables for owner/name: a single {repo} variable would encode the '/' as %2F. */
    private static Map<String, String> repo(String fullName, String key, String value) {
        String[] parts = fullName.split("/", 2);
        return Map.of("owner", parts[0], "name", parts[1], key, value);
    }

    /** Installation tokens last an hour; one is reused until 5 minutes before it expires. */
    private String installationToken(long installationId) {
        Token token = tokens.get(installationId);
        if (token != null && token.expiresAt().isAfter(Instant.now().plusSeconds(300))) return token.token();
        Token fresh = http.post().uri("/app/installations/{id}/access_tokens", installationId)
                .header("Authorization", "Bearer " + appJwt())
                .body(Map.of("permissions", Map.of("contents", "read"))) // least privilege, even if the app has more
                .retrieve().body(Token.class);
        tokens.put(installationId, fresh);
        return fresh.token();
    }

    /** A 9-minute RS256 JWT identifying the app, signed with its private key. */
    String appJwt() {
        if (appId.isBlank() || privateKeyPath.isBlank()) {
            throw new IllegalStateException("Set GITHUB_APP_ID and GITHUB_PRIVATE_KEY_PATH");
        }
        long now = Instant.now().getEpochSecond();
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String unsigned = b64.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + b64.encodeToString(("{\"iat\":" + (now - 60) + ",\"exp\":" + (now + 540)
                + ",\"iss\":\"" + appId + "\"}").getBytes(StandardCharsets.UTF_8));
        try {
            Signature rsa = Signature.getInstance("SHA256withRSA");
            rsa.initSign(privateKey());
            rsa.update(unsigned.getBytes(StandardCharsets.US_ASCII));
            return unsigned + "." + b64.encodeToString(rsa.sign());
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Cannot sign the GitHub App JWT", e);
        }
    }

    /** Reads the key GitHub issues (PKCS#1 PEM) or a PKCS#8 PEM. */
    private PrivateKey privateKey() throws IOException, GeneralSecurityException {
        String pem = Files.readString(Path.of(privateKeyPath));
        boolean pkcs1 = pem.contains("BEGIN RSA PRIVATE KEY");
        byte[] der = Base64.getMimeDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", "").strip());
        if (pkcs1) {
            // Wrap the PKCS#1 key in a PKCS#8 envelope (rsaEncryption), which is what the JDK reads.
            int len = der.length;
            byte[] head = {0x30, (byte) 0x82, (byte) ((len + 22) >> 8), (byte) (len + 22),
                    0x02, 0x01, 0x00,
                    0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01,
                    0x05, 0x00,
                    0x04, (byte) 0x82, (byte) (len >> 8), (byte) len};
            byte[] wrapped = new byte[head.length + len];
            System.arraycopy(head, 0, wrapped, 0, head.length);
            System.arraycopy(der, 0, wrapped, head.length, len);
            der = wrapped;
        }
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Token(String token, Instant expiresAt) {
        @com.fasterxml.jackson.annotation.JsonCreator
        Token(@com.fasterxml.jackson.annotation.JsonProperty("token") String token,
              @com.fasterxml.jackson.annotation.JsonProperty("expires_at") String expiresAt) {
            this(token, Instant.parse(expiresAt));
        }
    }

    public record AvailableRepo(long installationId, long id, String fullName, String defaultBranch, String language) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Installations(List<Installation> installations) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        record Installation(long id) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record InstallationRepos(List<Repo> repositories) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        record Repo(long id, @com.fasterxml.jackson.annotation.JsonProperty("full_name") String fullName,
                    @com.fasterxml.jackson.annotation.JsonProperty("default_branch") String defaultBranch,
                    String language) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HeadCommit(String sha, Details commit) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Details(Person committer) {
        }

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Person(String date) {
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Tree(List<Entry> tree, boolean truncated) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Entry(String path, String type, String sha, Long size) { // folders have no size
        }
    }
}
