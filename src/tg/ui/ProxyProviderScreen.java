package tg.ui;

import javax.microedition.lcdui.Choice;
import javax.microedition.lcdui.ChoiceGroup;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.StringItem;
import javax.microedition.lcdui.TextField;

import tg.mt.ProxyProvider;
import tg.mt.ProxySecret;

/** Provider credentials and the last successfully downloaded list. */
public final class ProxyProviderScreen extends Form
{
    public static final Command REFRESH = new Command("Refresh", Command.SCREEN, 1);
    public static final Command USE_SELECTED = new Command("Use selected", Command.SCREEN, 2);
    public static final Command FIND_WORKING = new Command("Find working", Command.SCREEN, 3);

    private final ChoiceGroup access = new ChoiceGroup("Access", Choice.EXCLUSIVE,
            new String[] { "Public", "Private" }, null);
    private final TextField host = new TextField("Provider host", "", ProxyProvider.MAX_HOST,
            TextField.ANY | TextField.NON_PREDICTIVE);
    private final TextField port = new TextField("Provider port", "", 5, TextField.NUMERIC);
    private final TextField credential = new TextField("Private profile", "",
            ProxyProvider.MAX_PROFILE, TextField.ANY | TextField.PASSWORD | TextField.SENSITIVE
            | TextField.NON_PREDICTIVE);
    private final ChoiceGroup proxies = new ChoiceGroup("Saved proxies", Choice.EXCLUSIVE);
    private final StringItem status = new StringItem(null, "");
    private ProxyProvider.Snapshot snapshot;

    public ProxyProviderScreen(ProxyProvider.Snapshot snapshot)
    {
        super("MTProxy Provider");
        append(access);
        append(host);
        append(port);
        append(credential);
        append(status);
        append(proxies);
        addCommand(REFRESH);
        showSnapshot(snapshot);
    }

    public ProxyProvider.Profile requestedProfile()
    {
        if (access.getSelectedIndex() == 0)
        {
            return ProxyProvider.Profile.publicEndpoint(host.getString(), port.getString());
        }
        String code = credential.getString().trim();
        if (code.length() == 0 && snapshot.profile != null && snapshot.profile.isPrivate())
        {
            return snapshot.profile;
        }
        ProxyProvider.Profile profile = ProxyProvider.Profile.parse(code);
        if (!profile.isPrivate()) { throw new IllegalArgumentException("Invalid private profile"); }
        return profile;
    }

    public ProxyProvider.Catalogue catalogue() { return snapshot.catalogue; }

    public ProxySecret.ParsedLink selected()
    {
        int index = proxies.getSelectedIndex();
        return index < 0 ? null : snapshot.catalogue.at(index);
    }

    public void showSnapshot(ProxyProvider.Snapshot next)
    {
        snapshot = next;
        ProxyProvider.Profile profile = next.profile;
        host.setString(profile == null ? "" : profile.host);
        port.setString(profile == null ? "" : String.valueOf(profile.port));
        access.setSelectedIndex(profile != null && profile.isPrivate() ? 1 : 0, true);
        credential.setString("");
        credential.setLabel(profile != null && profile.isPrivate()
                ? "Replace saved private profile" : "Private profile");

        proxies.deleteAll();
        if (next.catalogue != null)
        {
            for (int i = 0; i < next.catalogue.size(); i++)
            {
                ProxySecret.ParsedLink link = next.catalogue.at(i);
                proxies.append(link.host + ":" + link.port, null);
            }
        }
        if (proxies.size() == 0)
        {
            removeCommand(USE_SELECTED);
            removeCommand(FIND_WORKING);
        }
        else
        {
            addCommand(USE_SELECTED);
            addCommand(FIND_WORKING);
        }
        status(next.catalogue == null ? "No saved catalogue" : proxies.size() + " proxies saved");
    }

    public void status(String message) { status.setText(message); }
}
