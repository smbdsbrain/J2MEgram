package tg.plat;

import java.io.IOException;

import tg.crypto.Rng;
import tg.io.FakeTlsTransport;
import tg.io.ObfuscatedTransport;
import tg.io.Transport;
import tg.mt.AbridgedLink;
import tg.mt.ConnectionConfig;
import tg.mt.Dc;
import tg.mt.DcEndpoint;
import tg.mt.HttpLink;
import tg.mt.IntermediateLink;
import tg.mt.LinkSpec;
import tg.mt.MtLinkFactory;
import tg.mt.ProxySecret;

/** Creates all device-side Phase-1 route variants. */
public final class MidpLinkFactory implements MtLinkFactory
{
    public LinkSpec create(int mode, int dcId, DcEndpoint endpoint,
                           ConnectionConfig config, Rng rng)
            throws IOException
    {
        String dcHost = endpoint == null ? Dc.address(dcId) : endpoint.host;
        int dcPort = endpoint == null ? Dc.PORT : endpoint.port;
        if (dcHost == null) { throw new IOException("no bootstrap address for dc" + dcId); }
        boolean media = endpoint != null && endpoint.mediaOnly;

        if (mode == ConnectionConfig.DIRECT)
        {
            return new LinkSpec(mode, new AbridgedLink(new MidpTransport()),
                    dcHost, dcPort, media);
        }
        if (mode == ConnectionConfig.DIRECT_OBFUSCATED)
        {
            Transport obfs = new ObfuscatedTransport(new MidpTransport(), rng,
                    ObfuscatedTransport.PROTOCOL_ABRIDGED, 0, null);
            return new LinkSpec(mode,
                    new AbridgedLink(obfs, true, "direct/obfuscated2/abridged"),
                    dcHost, dcPort, media);
        }
        if (mode == ConnectionConfig.MTPROXY)
        {
            if (!config.hasProxy()) { throw new IOException("MTProxy is not configured"); }
            ProxySecret secret = ProxySecret.parse(config.proxySecret);
            Transport stream = new MidpTransport();
            if (secret.fakeTls())
            {
                stream = new FakeTlsTransport(stream, rng, secret.key(), secret.domain());
            }
            int protocol = secret.padded()
                    ? ObfuscatedTransport.PROTOCOL_PADDED_INTERMEDIATE
                    : ObfuscatedTransport.PROTOCOL_INTERMEDIATE;
            // Media connections carry a negated dc id in the obfuscated2
            // header; a proxy routes on that byte pair, so getting it wrong
            // sends file traffic to the wrong end of the data centre.
            stream = new ObfuscatedTransport(stream, rng, protocol,
                    Dc.rawId(dcId, media), secret);
            return new LinkSpec(mode,
                    new IntermediateLink(stream, rng, secret.padded(), true,
                            secret.fakeTls() ? "mtproxy/faketls" :
                            (secret.padded() ? "mtproxy/padded" : "mtproxy/intermediate")),
                    config.proxyHost, config.proxyPort, media);
        }
        if (mode == ConnectionConfig.HTTP)
        {
            return new LinkSpec(mode,
                    // The literal-IP endpoint, as Telegram Desktop uses. The
                    // named *.web.telegram.org form answers POST /api with a
                    // 302 to core.telegram.org, so every request failed with
                    // "MTProto HTTP status 302" (seen on a Nokia 6303 classic).
                    // Gateways that refuse literal IPv4 origins still have the
                    // MTProxy route.
                    new HttpLink(new MidpHttpExecutor(), Dc.httpUrl(dcId)),
                    Dc.httpHost(dcId), 80, media);
        }
        throw new IOException("unsupported route mode " + mode);
    }
}
