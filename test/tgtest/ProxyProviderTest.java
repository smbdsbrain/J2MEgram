package tgtest;

import java.io.IOException;

import tg.crypto.NaClBox;
import tg.crypto.Rng;
import tg.io.Hex;
import tg.io.HttpResponse;
import tg.mt.ConnectionConfig;
import tg.mt.ProxyProvider;
import tg.tl.Utf8;

public final class ProxyProviderTest implements Test
{
    private static final String SERVER_PUBLIC =
            "07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c";
    private static final String CLIENT_PUBLIC =
            "5714769d116bf76436ae74bc793d2c30ad1903c59ac5273805c7e2698b410c36";
    private static final String ID = "00112233445566778899aabbccddeeff";
    private static final String LINK =
            "tg://proxy?server=relay.example&port=27468&secret=" + ID;
    private static final String CATALOGUE = "MPP1\n" + LINK + "\n";

    public String name() { return "mt/proxy-provider"; }

    public void run() throws Exception
    {
        boxVector();
        catalogueBounds();
        fetchAndSave();
        privateFetchRejectsChanges();
    }

    /** Generated independently with PyNaCl Box on deterministic test keys. */
    private static void boxVector()
    {
        byte[] message = range(0, 85);
        byte[] nonce = range(0, 24);
        byte[] wire = Hex.decode(
                "7eaebaa098ab3cd69689e75beabec0f90a50037541ed9290a4b75740b851379b14"
              + "375dc7f8daf58322435cf7af36485c2182412885946f0404494d3ce702dd562f4a"
              + "24e86be92ff0039257912c2e9bd4b0decf06ef442417542d40b5f1f348b4550a8ade2e");
        NaClBox box = new NaClBox(Hex.decode(SERVER_PUBLIC), range(101, 32));
        try
        {
            Assert.equal("libsodium encryption", Hex.encode(wire), Hex.encode(box.seal(nonce, message)));
            Assert.equal("libsodium decryption", Hex.encode(message),
                         Hex.encode(box.open(nonce, wire, 0, wire.length)));
            wire[30] ^= 1;
            Assert.isTrue("tampered tag or ciphertext rejected",
                          box.open(nonce, wire, 0, wire.length) == null);
        }
        finally { box.wipe(); }
        try
        {
            new NaClBox(new byte[32], range(101, 32));
            throw new AssertionError("low-order peer accepted");
        }
        catch (IllegalArgumentException expected) { }
    }

    private static void catalogueBounds()
    {
        Assert.equal("empty is valid", 0, ProxyProvider.Catalogue.parse("MPP1\n").size());
        StringBuffer list = new StringBuffer("MPP1\n");
        for (int i = 0; i < 12; i++)
        {
            list.append("tg://proxy?server=relay").append(i).append(".example&port=27468&secret=")
                    .append(ID).append('\n');
        }
        Assert.equal("size bound, no row bound", 12, ProxyProvider.Catalogue.parse(list.toString()).size());
        expectBadCatalogue(CATALOGUE + LINK + "\n");
        expectBadCatalogue(CATALOGUE + "junk\n");
        expectBadCatalogue(list.toString() + list.toString() + list.toString()
                           + list.toString() + list.toString());
    }

    private static void fetchAndSave() throws Exception
    {
        final ProxyProvider.Profile pub = ProxyProvider.Profile.publicEndpoint("LOCALHOST", "27469");
        ProxyProvider.Catalogue publicList = ProxyProvider.fetch(pub, new ProxyProvider.Http()
        {
            public HttpResponse exchange(String url, byte[] body, int limit)
            {
                Assert.equal("public URL", "http://localhost:27469/v1/proxies", url);
                Assert.isTrue("GET has no body", body == null);
                return new HttpResponse(200, Utf8.encode(CATALOGUE));
            }
        }, null);
        Assert.equal("public list", 1, publicList.size());
        ProxyProvider.Profile profile = privateProfile(range(101, 32));
        TestProvider remote = new TestProvider(false, false);
        ProxyProvider.Catalogue list = ProxyProvider.fetch(profile, remote, Rng.forTesting(range(0, 32)));
        Assert.equal("private list", "relay.example", list.at(0).host);
        Assert.equal("two private requests", 2, remote.calls);

        MemoryAuthKeyStore store = new MemoryAuthKeyStore();
        Assert.equal("built-in provider selected once", "fallback.example",
                ProxyProvider.Snapshot.load(store, "fallback.example:1").profile.host);
        store.saveString(ProxyProvider.STORE_KEY, new ProxyProvider.Snapshot(profile, list).encode());
        ProxyProvider.Snapshot restored = ProxyProvider.Snapshot.load(store, "other.example:1");
        Assert.equal("saved provider wins", profile.host, restored.profile.host);
        Assert.equal("saved list restored", 1, restored.catalogue.size());
        Assert.isTrue("private mode restored", restored.profile.isPrivate());
        ConnectionConfig route = new ConnectionConfig();
        Assert.isTrue("apply selected proxy", route.selectProxy(store, restored.catalogue.at(0)));
        route = new ConnectionConfig();
        route.load(store);
        Assert.equal("selected mode", ConnectionConfig.MTPROXY, route.mode);
        Assert.equal("selected host", list.at(0).host, route.proxyHost);
        Assert.equal("selected secret", ID, route.proxySecret);
    }

    private static void privateFetchRejectsChanges()
    {
        expectFetchFailure(privateProfile(range(201, 32)), new TestProvider(false, false), 1);
        expectFetchFailure(privateProfile(range(101, 32)), new TestProvider(true, false), 1);
        expectFetchFailure(privateProfile(range(101, 32)), new TestProvider(false, true), 2);
    }

    private static ProxyProvider.Profile privateProfile(byte[] secret)
    {
        return ProxyProvider.Profile.parse("mpp1:provider.example:27469:" + ID + ":"
                                           + SERVER_PUBLIC + ":" + Hex.encode(secret));
    }

    private static void expectFetchFailure(ProxyProvider.Profile profile, TestProvider remote, int calls)
    {
        try
        {
            ProxyProvider.fetch(profile, remote, Rng.forTesting(range(0, 32)));
            throw new AssertionError("invalid private response accepted");
        }
        catch (IOException expected)
        {
            Assert.equal("stops without downgrade", calls, remote.calls);
        }
    }

    private static void expectBadCatalogue(String list)
    {
        try
        {
            ProxyProvider.Catalogue.parse(list);
            throw new AssertionError("invalid catalogue accepted");
        }
        catch (IllegalArgumentException expected) { }
    }

    private static byte[] range(int first, int length)
    {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) { bytes[i] = (byte) (first + i); }
        return bytes;
    }

    private static final class TestProvider implements ProxyProvider.Http
    {
        final NaClBox box = new NaClBox(Hex.decode(CLIENT_PUBLIC), range(1, 32));
        final boolean wrongEcho;
        final boolean tampered;
        final byte[] nonce = range(40, 24);
        byte[] clientNonce;
        int calls;

        TestProvider(boolean wrongEcho, boolean tampered)
        {
            this.wrongEcho = wrongEcho;
            this.tampered = tampered;
        }

        public HttpResponse exchange(String url, byte[] body, int limit)
        {
            calls++;
            Assert.isTrue("private uses POST", body != null);
            Assert.isTrue("request ID", Hex.equals(body, 0, Hex.decode(ID), 0, 16));
            if (calls == 1)
            {
                Assert.isTrue("challenge URL", url.endsWith("/v1/challenge"));
                Assert.equal("challenge body", 32, body.length);
                clientNonce = new byte[16];
                System.arraycopy(body, 16, clientNonce, 0, 16);
                nonce[23] = 0;
                byte[] boxBytes = box.seal(nonce, wrongEcho ? new byte[16] : clientNonce);
                byte[] answer = new byte[55];
                System.arraycopy(nonce, 0, answer, 0, 23);
                System.arraycopy(boxBytes, 0, answer, 23, 32);
                return new HttpResponse(200, answer);
            }
            Assert.isTrue("catalogue URL", url.endsWith("/v1/proxies"));
            Assert.equal("proof body", 71, body.length);
            Assert.isTrue("challenge returned", Hex.equals(body, 16, nonce, 0, 23));
            nonce[23] = 1;
            Assert.isTrue("client proved possession",
                          Hex.equals(clientNonce, box.open(nonce, body, 39, 32)));
            nonce[23] = 2;
            byte[] answer = box.seal(nonce, Utf8.encode(CATALOGUE));
            if (tampered) { answer[0] ^= 1; }
            return new HttpResponse(200, answer);
        }
    }
}
