package tgtest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import javax.microedition.lcdui.ChoiceGroup;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Item;
import javax.microedition.lcdui.StringItem;
import javax.microedition.lcdui.TextField;

/** Provider acceptance tests against the packaged MIDlet with an isolated RMS. */
public final class ProxyProviderEmulatorDriver
{
    public static void main(String[] args) throws Exception
    {
        EmulatorHarness.install("proxy-provider-e2e", 240, 320);
        EmulatorHarness app = new EmulatorHarness();
        int exit = 1;
        try
        {
            app.start();
            awaitReady(app);
            press(app, "MTProxy Provider");
            require(app.awaitTitle("MTProxy Provider", 5000), "provider menu");
            Form screen = (Form) app.current();
            String role = args[0];
            if ("public".equals(role))
            {
                field(screen, "Provider host").setString(args[1]);
                field(screen, "Provider port").setString(args[2]);
            }
            else if ("paste".equals(role))
            {
                choice(screen, "Access").setSelectedIndex(1, true);
                byte[] profile = Files.readAllBytes(Paths.get(args[1]));
                field(screen, "Private profile").setString(new String(profile, StandardCharsets.US_ASCII).trim());
            }
            else if ("live".equals(role))
            {
                require(choice(screen, "Access").getSelectedIndex() == 1, "embedded private profile");
            }

            if ("restored".equals(role))
            {
                ChoiceGroup saved = choice(screen, "Saved proxies");
                require(saved.size() == 2, "two proxies restored from RMS");
                String expected = saved.getString(1);
                press(app, "Find working");
                require(app.awaitTitle("J2MEgram", 50000), "probe selects a working proxy");
                require(formText(app.current()).contains("MTProxy: " + expected),
                        "probe skips the unavailable first proxy");
                System.out.println("Saved catalogue restored and automatic check skipped the failed proxy.");
            }
            else
            {
                press(app, "Refresh");
                require(app.awaitCommand("Use selected", 50000), "catalogue downloaded");
                ChoiceGroup saved = choice((Form) app.current(), "Saved proxies");
                int count = "public".equals(role) ? 2 : 1;
                require(saved.size() >= count, "catalogue entry count");
                String selected = saved.getString(0);
                press(app, "Use selected");
                require(app.awaitTitle("J2MEgram", 5000), "route applied");
                require(formText(app.current()).contains("MTProxy: " + selected), "selected route recorded");
                require(formText(app.current()).contains("Mode: mtproxy"), "selected route enabled");
                if ("live".equals(role))
                {
                    press(app, "Connect");
                    // The number screen is only shown after the selected route's
                    // help.getConfig preflight and account authorization check.
                    require(app.awaitTitle("Phone number", 105000), "Telegram preflight via selected MTProxy");
                }
                System.out.println("Packaged client verified provider role " + role + ".");
            }
            exit = 0;
        }
        catch (AssertionError e)
        {
            System.out.println("Provider emulator verification failed: " + e.getMessage());
        }
        catch (Exception e)
        {
            System.out.println("Provider emulator verification failed: " + e.getClass().getName());
        }
        finally
        {
            app.stop();
            System.exit(exit);
        }
    }

    private static void awaitReady(EmulatorHarness app) throws Exception
    {
        long until = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Form && !formText(current).contains("Measuring available memory"))
            {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("initial heap measurement");
    }

    private static void press(EmulatorHarness app, String label) throws Exception
    {
        require(app.press(label), "command " + label);
    }

    private static ChoiceGroup choice(Form screen, String label)
    {
        return (ChoiceGroup) item(screen, label);
    }

    private static TextField field(Form screen, String label)
    {
        return (TextField) item(screen, label);
    }

    private static Item item(Form screen, String label)
    {
        for (int i = 0; i < screen.size(); i++)
        {
            Item item = screen.get(i);
            if (label.equals(item.getLabel())) { return item; }
        }
        throw new AssertionError("missing field " + label);
    }

    private static String formText(Displayable screen)
    {
        if (!(screen instanceof Form)) { return ""; }
        Form form = (Form) screen;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < form.size(); i++)
        {
            Item item = form.get(i);
            if (item instanceof StringItem) { text.append(((StringItem) item).getText()); }
        }
        return text.toString();
    }

    private static void require(boolean ok, String condition)
    {
        if (!ok) { throw new AssertionError(condition); }
    }
}
