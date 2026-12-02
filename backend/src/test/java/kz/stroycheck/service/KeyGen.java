package kz.stroycheck.service;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

public class KeyGen {
    public static void main(String[] args) throws Exception {
        Security.addProvider(new BouncyCastleProvider());

        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("ECDH", "BC");
        keyPairGenerator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keyPair = keyPairGenerator.generateKeyPair();

        // p256dh is the uncompressed public key
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        byte[] x = publicKey.getW().getAffineX().toByteArray();
        byte[] y = publicKey.getW().getAffineY().toByteArray();

        byte[] uncompressed = new byte[65];
        uncompressed[0] = 0x04;

        // Ensure x and y are exactly 32 bytes (pad if necessary)
        System.arraycopy(
                x,
                x.length > 32 ? x.length - 32 : 0,
                uncompressed,
                33 - (x.length > 32 ? 32 : x.length),
                x.length > 32 ? 32 : x.length);
        System.arraycopy(
                y,
                y.length > 32 ? y.length - 32 : 0,
                uncompressed,
                65 - (y.length > 32 ? 32 : y.length),
                y.length > 32 ? 32 : y.length);

        String p256dh = Base64.getUrlEncoder().withoutPadding().encodeToString(uncompressed);

        byte[] auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        String authStr = Base64.getUrlEncoder().withoutPadding().encodeToString(auth);

        System.out.println("p256dh: " + p256dh);
        System.out.println("auth: " + authStr);
    }
}
