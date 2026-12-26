package dev.phrasecraft.english;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.net.ssl.HttpsURLConnection;

final class MatchClient {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "linguaforge_partner_practice";
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private final String origin;

    MatchClient(String origin) {
        this.origin = origin;
    }

    static final class ServiceError extends IOException {
        final String code;

        ServiceError(String code) {
            this.code = code;
        }
    }

    JSONObject post(String operation, JSONObject body) throws IOException, JSONException, GeneralSecurityException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(origin + "/v1/" + operation).openConnection();
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setConnectTimeout(6_000);
            connection.setReadTimeout(6_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + installationToken());
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setFixedLengthStreamingMode(payload.length);
            connection.setDoOutput(true);
            try (OutputStream stream = connection.getOutputStream()) {
                stream.write(payload);
            }
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400) throw new IOException("Unexpected redirect");
            InputStream response = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (response == null) throw new IOException("Empty response");
            JSONObject result;
            try (response) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] chunk = new byte[1024];
                for (int count; (count = response.read(chunk)) != -1; ) {
                    if (bytes.size() + count > 8_192) throw new IOException("Response too large");
                    bytes.write(chunk, 0, count);
                }
                result = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            }
            if (status != 200) throw new ServiceError(result.optString("error", "unavailable"));
            return result;
        } finally {
            connection.disconnect();
        }
    }

    void forgetIdentity() throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        store.deleteEntry(KEY_ALIAS);
    }

    private String installationToken() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        SecretKey secret = (SecretKey) store.getKey(KEY_ALIAS, null);
        if (secret == null) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, KEYSTORE);
            generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(256).setDigests(KeyProperties.DIGEST_SHA256).build());
            secret = generator.generateKey();
        }
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(secret);
        byte[] proof = mac.doFinal("linguaforge-partner-practice-v1".getBytes(StandardCharsets.UTF_8));
        char[] result = new char[proof.length * 2];
        for (int i = 0; i < proof.length; i++) {
            result[i * 2] = HEX[(proof[i] & 0xff) >>> 4];
            result[i * 2 + 1] = HEX[proof[i] & 0x0f];
        }
        return new String(result);
    }
}
