package com.rbomze.videodrop;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Date;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

/**
 * Self-signed server certificate, generated locally on first use. The private key
 * lives in the Android Keystore and never leaves the device.
 */
public class TlsSupport {
    private static final String ALIAS = "videodrop-tls";
    private static SSLContext ctx;

    /** Creates the key pair + self-signed certificate if missing or expired. */
    static synchronized void ensureKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            // The key is only thrown away when the certificate has really expired (or is missing). It is never
            // deleted because of a read error or because the TV's clock is not set yet after a boot: the phones
            // pin this certificate, so a new one means scanning the QR code again.
            X509Certificate cert = (X509Certificate) ks.getCertificate(ALIAS);
            if (cert != null) {
                try { cert.checkValidity(); return; }
                catch (java.security.cert.CertificateNotYetValidException clockNotSet) { return; }
                catch (java.security.cert.CertificateExpiredException expired) { /* make a new one below */ }
            }
            ks.deleteEntry(ALIAS); ctx = null;
        }
        long now = System.currentTimeMillis();
        KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
        g.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                        KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
            .setCertificateSubject(new X500Principal("CN=VideoDrop"))
            .setCertificateSerialNumber(BigInteger.valueOf(now))
            .setCertificateNotBefore(new Date(now - 24L * 3600 * 1000))
            .setCertificateNotAfter(new Date(now + 3650L * 24 * 3600 * 1000))
            .build());
        g.generateKeyPair();
    }

    static synchronized SSLContext context() throws Exception {
        ensureKey();
        if (ctx != null) return ctx;
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, null);
        SSLContext c = SSLContext.getInstance("TLS");
        c.init(kmf.getKeyManagers(), null, null);
        return ctx = c;
    }

    /** SHA-256 fingerprint of the certificate, as shown in browsers' certificate dialogs. */
    static String fingerprint() {
        try {
            ensureKey();
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            byte[] d = MessageDigest.getInstance("SHA-256").digest(ks.getCertificate(ALIAS).getEncoded());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < d.length; i++) sb.append(i > 0 ? ":" : "").append(String.format("%02X", d[i]));
            return sb.toString();
        } catch (Exception e) { return "unavailable (" + e.getMessage() + ")"; }
    }
}
