package tg.plat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import javax.microedition.io.Connection;
import javax.microedition.io.Connector;
import javax.microedition.io.HttpConnection;
import javax.microedition.io.SocketConnection;

import tg.crypto.Rng;
import tg.io.DelayedWake;
import tg.io.HttpResponse;
import tg.mt.Dc;
import tg.mt.Handshake;
import tg.mt.MsgIdGen;
import tg.mt.MtLink;
import tg.mt.MtPlain;
import tg.mt.ProxyProvider;
import tg.mt.ProxySecret;

/** One refresh or selection action. Only the current connection can be closed. */
public final class MidpProviderIo implements ProxyProvider.Http
{
    private static final int TIMEOUT_MS = 20000;
    private Attempt active;
    private boolean cancelled;

    public synchronized void cancel()
    {
        cancelled = true;
        if (active != null) { active.watchdog.schedule(0); }
    }

    private synchronized Attempt begin() throws IOException
    {
        if (cancelled) { throw new IOException("Provider operation cancelled"); }
        active = new Attempt();
        active.watchdog.schedule(TIMEOUT_MS);
        return active;
    }

    private synchronized void finish(Attempt attempt)
    {
        attempt.disarm();
        active = null;
    }

    public HttpResponse exchange(String url, byte[] body, int maxResponse) throws IOException
    {
        Attempt attempt = begin();
        HttpConnection conn = null;
        OutputStream out = null;
        InputStream in = null;
        try
        {
            conn = (HttpConnection) Connector.open(url, Connector.READ_WRITE, true);
            attempt.attach(conn);
            conn.setRequestMethod(body == null ? HttpConnection.GET : HttpConnection.POST);
            conn.setRequestProperty("Cache-Control", "no-cache");
            if (body != null)
            {
                conn.setRequestProperty("Content-Type", "application/octet-stream");
                conn.setRequestProperty("Content-Length", String.valueOf(body.length));
                out = conn.openOutputStream();
                out.write(body);
                out.close();
                out = null;
            }
            int status = conn.getResponseCode();
            if (status != HttpConnection.HTTP_OK) { return new HttpResponse(status, null); }
            long length = MidpHttpExecutor.checkedLength(conn, maxResponse);
            in = conn.openInputStream();
            byte[] data = MidpHttpExecutor.readBounded(in, length, maxResponse);
            attempt.check();
            return new HttpResponse(status, data);
        }
        catch (IOException e)
        {
            attempt.check();
            throw new IOException("Could not read the MTProxy provider response");
        }
        catch (SecurityException e)
        {
            throw new IOException("Phone denied access to the MTProxy provider");
        }
        finally
        {
            if (out != null) { try { out.close(); } catch (IOException ignored) { } }
            if (in != null) { try { in.close(); } catch (IOException ignored) { } }
            close(conn);
            finish(attempt);
        }
    }

    public ProxySecret.ParsedLink findWorking(ProxyProvider.Catalogue list, int dc, Rng rng)
    {
        for (int i = 0; i < list.size(); i++)
        {
            Attempt attempt;
            try { attempt = begin(); }
            catch (IOException cancelled) { return null; }
            ProxySecret.ParsedLink proxy = list.at(i);
            MtLink link = null;
            try
            {
                link = MidpLinkFactory.proxyLink(new MidpTransport(attempt), rng,
                                               proxy.secret, dc, false, 4096);
                link.connect(proxy.host, proxy.port, TIMEOUT_MS);
                new Handshake(new MtPlain(link, new MsgIdGen()), rng, dc, Dc.isTest()).probe();
                attempt.check();
                return proxy;
            }
            catch (IOException ignored) { }
            catch (SecurityException ignored) { }
            finally
            {
                if (link != null) { link.close(); }
                finish(attempt);
            }
        }
        return null;
    }

    private static void close(Connection connection)
    {
        if (connection != null) { try { connection.close(); } catch (Exception ignored) { } }
    }

    private static final class Attempt implements DelayedWake.Wake, MidpTransport.Opened
    {
        private final DelayedWake watchdog = new DelayedWake("provider I/O", this);
        private Connection connection;
        private boolean expired;

        public void opened(SocketConnection socket) throws IOException { attach(socket); }

        synchronized void attach(Connection next) throws IOException
        {
            // The caller owns and closes next if Connector.open outlived the timer.
            check();
            connection = next;
        }

        synchronized void check() throws IOException
        {
            if (expired) { throw new IOException("Provider operation timed out or was cancelled"); }
        }

        synchronized void disarm()
        {
            connection = null;
            watchdog.cancel();
        }

        public void onWake()
        {
            Connection toClose;
            synchronized (this)
            {
                expired = true;
                toClose = connection;
                connection = null;
            }
            close(toClose);
        }
    }
}
