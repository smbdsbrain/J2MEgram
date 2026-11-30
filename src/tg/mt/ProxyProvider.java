package tg.mt;

import java.io.IOException;
import java.util.Vector;

import tg.crypto.NaClBox;
import tg.crypto.Rng;
import tg.io.Hex;
import tg.io.HttpResponse;

/** Provider profiles, authenticated catalogue retrieval and the RMS snapshot. */
public final class ProxyProvider
{
    public static final String STORE_KEY = "net.provider.v1";
    public static final int MAX_CATALOGUE = 4096;
    public static final int MAX_HOST = 253;
    public static final int MAX_PROFILE = 428;
    private static final String VERSION = "MPP1\n";
    private static final String LINK_PREFIX = "tg://proxy?server=";

    public interface Http
    {
        /** A null body means GET, a binary body means POST. */
        HttpResponse exchange(String url, byte[] body, int maxResponse) throws IOException;
    }

    private ProxyProvider() { }

    public static final class Profile
    {
        public final String host;
        public final int port;
        private final String encoded;
        private final byte[] id;
        private final byte[] serverPublic;
        private final byte[] clientPrivate;

        private Profile(String host, int port, byte[] id, byte[] serverPublic,
                        byte[] clientPrivate)
        {
            this.host = host;
            this.port = port;
            this.id = id;
            this.serverPublic = serverPublic;
            this.clientPrivate = clientPrivate;
            String endpoint = host + ":" + port;
            encoded = id == null ? endpoint : "mpp1:" + endpoint + ":"
                    + Hex.encode(id) + ":" + Hex.encode(serverPublic) + ":"
                    + Hex.encode(clientPrivate);
        }

        public boolean isPrivate() { return id != null; }

        public static Profile publicEndpoint(String host, String port)
        {
            return new Profile(normalizeHost(host.trim()), parsePort(port.trim()),
                               null, null, null);
        }

        public static Profile parse(String value)
        {
            value = value.trim();
            if (value.length() > MAX_PROFILE) { throw badProfile(); }
            if (!value.startsWith("mpp1:"))
            {
                int at = value.indexOf(':');
                if (at < 0) { throw badProfile(); }
                return publicEndpoint(value.substring(0, at), value.substring(at + 1));
            }
            String[] fields = new String[5];
            int from = 5;
            for (int i = 0; i < fields.length - 1; i++)
            {
                int end = value.indexOf(':', from);
                if (end < 0) { throw badProfile(); }
                fields[i] = value.substring(from, end);
                from = end + 1;
            }
            fields[4] = value.substring(from);
            return new Profile(normalizeHost(fields[0]), parsePort(fields[1]),
                               fixedHex(fields[2], 16), fixedHex(fields[3], 32),
                               fixedHex(fields[4], 32));
        }
    }

    public static final class Catalogue
    {
        private final String encoded;
        private final ProxySecret.ParsedLink[] links;

        private Catalogue(String encoded, ProxySecret.ParsedLink[] links)
        {
            this.encoded = encoded;
            this.links = links;
        }

        public int size() { return links.length; }

        public ProxySecret.ParsedLink at(int index) { return links[index]; }

        public static Catalogue parse(String value)
        {
            if (value.length() > MAX_CATALOGUE || !value.startsWith(VERSION)
                    || !value.endsWith("\n"))
            {
                throw badCatalogue();
            }
            Vector links = new Vector();
            int from = VERSION.length();
            while (from < value.length())
            {
                int end = value.indexOf('\n', from);
                String row = value.substring(from, end);
                ProxySecret.ParsedLink link = ProxySecret.parseLink(row);
                String canonical = LINK_PREFIX + normalizeHost(link.host) + "&port="
                        + link.port + "&secret=" + link.secret.encode();
                if (!canonical.equals(row)) { throw badCatalogue(); }
                for (int i = 0; i < links.size(); i++)
                {
                    ProxySecret.ParsedLink earlier = (ProxySecret.ParsedLink) links.elementAt(i);
                    if (earlier.port == link.port && earlier.host.equals(link.host))
                    {
                        throw badCatalogue();
                    }
                }
                links.addElement(link);
                from = end + 1;
            }
            ProxySecret.ParsedLink[] result = new ProxySecret.ParsedLink[links.size()];
            links.copyInto(result);
            return new Catalogue(value, result);
        }
    }

    public static final class Snapshot
    {
        public final Profile profile;
        public final Catalogue catalogue;

        public Snapshot(Profile profile, Catalogue catalogue)
        {
            this.profile = profile;
            this.catalogue = catalogue;
        }

        public String encode() { return profile.encoded + "\n" + catalogue.encoded; }

        public static Snapshot load(AuthKeyStore store, String builtIn)
        {
            String record = store.loadString(STORE_KEY);
            if (record != null)
            {
                try
                {
                    if (record.length() <= MAX_PROFILE + 1 + MAX_CATALOGUE)
                    {
                        int end = record.indexOf('\n');
                        if (end > 0)
                        {
                            Profile profile = Profile.parse(record.substring(0, end));
                            return new Snapshot(profile, Catalogue.parse(record.substring(end + 1)));
                        }
                    }
                }
                catch (IllegalArgumentException ignored) { }
                return new Snapshot(null, null);
            }
            try
            {
                if (builtIn != null && builtIn.length() != 0)
                {
                    return new Snapshot(Profile.parse(builtIn), null);
                }
            }
            catch (IllegalArgumentException ignored) { }
            return new Snapshot(null, null);
        }
    }

    public static Catalogue fetch(Profile profile, Http http, Rng rng) throws IOException
    {
        String base = "http://" + profile.host + ":" + profile.port + "/v1/";
        byte[] body = profile.isPrivate() ? fetchPrivate(profile, http, rng, base)
                : response(http, base + "proxies", null, MAX_CATALOGUE);
        try
        {
            char[] ascii = new char[body.length];
            for (int i = 0; i < body.length; i++)
            {
                if (body[i] < 0) { throw badCatalogue(); }
                ascii[i] = (char) body[i];
            }
            return Catalogue.parse(new String(ascii));
        }
        catch (IllegalArgumentException e) { throw new IOException("Invalid provider catalogue"); }
        finally { wipe(body); }
    }

    private static byte[] fetchPrivate(Profile p, Http http, Rng rng, String base) throws IOException
    {
        NaClBox box;
        try { box = new NaClBox(p.serverPublic, p.clientPrivate); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid provider key"); }
        try
        {
            byte[] clientNonce = rng.nextBytes(16);
            byte[] request = new byte[32];
            System.arraycopy(p.id, 0, request, 0, 16);
            System.arraycopy(clientNonce, 0, request, 16, 16);
            byte[] challenge = response(http, base + "challenge", request, 55);
            if (challenge.length != 55) { throw authenticationFailed(); }
            byte[] nonce = new byte[24];
            System.arraycopy(challenge, 0, nonce, 0, 23);
            byte[] echoed = box.open(nonce, challenge, 23, 32);
            if (!Hex.equals(clientNonce, echoed)) { throw authenticationFailed(); }

            nonce[23] = 1;
            byte[] proof = box.seal(nonce, clientNonce);
            request = new byte[71];
            System.arraycopy(p.id, 0, request, 0, 16);
            System.arraycopy(nonce, 0, request, 16, 23);
            System.arraycopy(proof, 0, request, 39, proof.length);
            byte[] reply = response(http, base + "proxies", request, MAX_CATALOGUE + 16);
            nonce[23] = 2;
            byte[] plain = box.open(nonce, reply, 0, reply.length);
            if (plain == null) { throw authenticationFailed(); }
            return plain;
        }
        finally { box.wipe(); }
    }

    private static byte[] response(Http http, String url, byte[] request, int limit)
            throws IOException
    {
        HttpResponse result = http.exchange(url, request, limit);
        if (result.status == 403) { throw authenticationFailed(); }
        if (result.status == 429) { throw new IOException("Provider busy. Try again shortly."); }
        if (result.status != 200) { throw new IOException("Provider HTTP " + result.status); }
        if (result.body == null || result.body.length > limit)
        {
            throw new IOException("Provider response too large");
        }
        return result.body;
    }

    private static IOException authenticationFailed()
    {
        return new IOException("Provider authentication failed");
    }

    private static void wipe(byte[] bytes)
    {
        for (int i = 0; i < bytes.length; i++) { bytes[i] = 0; }
    }

    private static byte[] fixedHex(String text, int bytes)
    {
        if (text.length() != bytes * 2) { throw badProfile(); }
        for (int i = 0; i < text.length(); i++)
        {
            char c = text.charAt(i);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f') && !(c >= 'A' && c <= 'F'))
            {
                throw badProfile();
            }
        }
        return Hex.decode(text);
    }

    private static String normalizeHost(String host)
    {
        int len = host.length();
        if (len == 0 || len > MAX_HOST) { throw badProfile(); }
        char[] result = new char[len];
        int label = 0;
        for (int i = 0; i < len; i++)
        {
            char c = host.charAt(i);
            if (c >= 'A' && c <= 'Z') { c = (char) (c + 'a' - 'A'); }
            if (c == '.')
            {
                if (label == 0 || result[i - 1] == '-') { throw badProfile(); }
                label = 0;
            }
            else
            {
                boolean alnum = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
                if ((!alnum && (c != '-' || label == 0)) || ++label > 63)
                {
                    throw badProfile();
                }
            }
            result[i] = c;
        }
        if (label == 0 || result[len - 1] == '-') { throw badProfile(); }
        return new String(result);
    }

    private static int parsePort(String text)
    {
        int n = text.length();
        if (n == 0 || n > 5) { throw badProfile(); }
        int port = 0;
        for (int i = 0; i < n; i++)
        {
            int digit = text.charAt(i) - '0';
            if (digit < 0 || digit > 9) { throw badProfile(); }
            port = port * 10 + digit;
        }
        if (port < 1 || port > 65535) { throw badProfile(); }
        return port;
    }

    private static IllegalArgumentException badProfile()
    {
        return new IllegalArgumentException("Invalid provider address or profile");
    }

    private static IllegalArgumentException badCatalogue()
    {
        return new IllegalArgumentException("Invalid provider catalogue");
    }
}
