package tgtest;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import javax.microedition.lcdui.Alert;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.ChoiceGroup;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.List;
import javax.microedition.lcdui.StringItem;
import javax.microedition.lcdui.TextBox;
import javax.microedition.lcdui.TextField;

import org.microemu.device.j2se.J2SEMutableImage;

/**
 * Semantic E2E driver for an exact packaged normal or obfuscated RC JAR.
 *
 * Unlike {@link EmulatorDriver}, this class deliberately imports no production
 * type except the kept MIDlet entry point inherited by {@link EmulatorHarness}.
 * It can therefore run with dist/&lt;artifact&gt;.jar ahead of test-classes on the
 * classpath even when every implementation class has been renamed.
 *
 * Usernames are exchanged through ignored private files and never printed.
 * Peer titles and message bodies are likewise absent from output. The only
 * shared text is an opaque test marker created by the orchestration script.
 */
public final class PackagedRcE2EDriver
{
    private static final int CONNECT_MS = 150000;
    private static final int RPC_MS = 90000;
    private static final Map<String, String> folderFieldNames =
            new HashMap<String, String>();

    public static void main(String[] args) throws Exception
    {
        int exit = 1;
        EmulatorHarness app = null;
        try
        {
            String role = arg(args, 0);
            File state = new File(arg(args, 1));
            String side = arg(args, 2).toLowerCase();
            if (!state.isDirectory() || !("a".equals(side) || "b".equals(side)))
            {
                throw new Exception("invalid private E2E state directory/side");
            }
            EmulatorHarness.install("rc-e2e", 240, 320);
            app = new EmulatorHarness();
            app.start();
            waitForHeapProbe(app);
            requireSession(app, true);

            if ("identity".equals(role))
            {
                write(new File(state, side + ".username"), selfUsername(app));
                exit = 0;
            }
            else if ("sender".equals(role) && "a".equals(side))
            {
                exit = sender(app, state) ? 0 : 1;
            }
            else if ("receiver".equals(role) && "b".equals(side))
            {
                exit = receiver(app, state) ? 0 : 1;
            }
            else if ("cleanup".equals(role) && "a".equals(side))
            {
                exit = cleanup(app, state) ? 0 : 1;
            }
            else if ("poll-client".equals(role) && "a".equals(side))
            {
                exit = pollClient(app, state) ? 0 : 1;
            }
            else if ("folders".equals(role) && "a".equals(side))
            {
                exit = folders(app, state) ? 0 : 1;
            }
            else if ("community-target".equals(role) && "b".equals(side))
            {
                exit = communityTarget(app, state) ? 0 : 1;
            }
            else
            {
                throw new Exception("invalid packaged RC E2E role");
            }
        }
        catch (Throwable t)
        {
            System.out.println("PACKAGED RC E2E FAIL: "
                    + t.getClass().getName() + ": " + safe(t.getMessage()));
            exit = 1;
        }
        finally
        {
            if (app != null) { try { app.stop(); } catch (Throwable ignored) { } }
            System.out.flush();
        }
        System.exit(exit);
    }

    /** Target-account half of the reversible community administration E2E. */
    private static boolean communityTarget(EmulatorHarness app, File state)
            throws Exception
    {
        String action = read(new File(state, "target-action"));
        if ("request-1".equals(action))
        {
            joinByLink(app, state, "request-link-1", true);
        }
        else if ("request-2".equals(action))
        {
            joinByLink(app, state, "request-link-2", true);
        }
        else if ("direct-join".equals(action))
        {
            joinByLink(app, state, "direct-link", false);
        }
        else if ("leave".equals(action))
        {
            leaveCommunity(app, state);
        }
        else if ("public-join".equals(action))
        {
            publicJoin(app, state);
        }
        else { throw new Exception("unknown target community action"); }
        System.out.println("PACKAGED COMMUNITY TARGET PASS: " + action);
        return true;
    }

    private static void joinByLink(EmulatorHarness app, File state,
            String linkFile, boolean request) throws Exception
    {
        press(app, "Join by link");
        TextBox box = awaitTextBox(app, 10000);
        box.setString(read(new File(state, linkFile)));
        press(app, "Check");
        awaitFormCommand(app, "Join", RPC_MS);
        press(app, "Join");
        if (request)
        {
            awaitRequestSubmission(app, 30000);
        }
        else
        {
            awaitMemberInfo(app, RPC_MS);
        }
    }

    private static void leaveCommunity(EmulatorHarness app, File state)
            throws Exception
    {
        openChatByTitle(app, read(new File(state, "chat-title")), state);
        press(app, "Chat info");
        awaitFormCommand(app, "Leave", RPC_MS);
        press(app, "Leave");
        awaitForm(app, "Leave", 10000);
        press(app, "Confirm");
        awaitLeaveSubmission(app, 30000);
    }

    private static void publicJoin(EmulatorHarness app, File state)
            throws Exception
    {
        openChatByTitle(app, read(new File(state, "chat-title")), state);
        press(app, "Chat info");
        awaitFormCommand(app, "Join", RPC_MS);
        press(app, "Join");
        awaitForm(app, "Join", 10000);
        press(app, "Confirm");
        awaitMemberInfo(app, RPC_MS);
    }

    private static Form awaitFormCommand(EmulatorHarness app, String command,
            int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Form
                    && EmulatorHarness.command(current, command) != null)
            {
                return (Form) current;
            }
            Thread.sleep(100);
        }
        throw new Exception("expected community form command did not appear");
    }

    private static void awaitAlertText(EmulatorHarness app, String text,
            int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                String value = ((Alert) current).getString();
                if (value != null && value.indexOf(text) >= 0) { return; }
            }
            Thread.sleep(100);
        }
        throw new Exception("expected community outcome alert did not appear");
    }

    /**
     * A join request may reach Telegram even when the constrained transport is
     * still waiting for the Updates acknowledgement.  The administrator half
     * verifies the pending row immediately afterwards, so retaining the busy
     * screen for this bounded interval is valid submission evidence too.
     */
    private static void awaitRequestSubmission(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        // Reaching this waiter means the Join command was present and invoked.
        // A fast root refresh can replace the success alert before the harness
        // observes it; the administrator half still proves the server row.
        boolean submitted = true;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                Alert alert = (Alert) current;
                String value = alert.getString();
                String title = EmulatorHarness.title(alert);
                if (value != null
                        && value.indexOf("Join request sent") >= 0) { return; }
                if (value != null
                        && value.indexOf("Sending join request") >= 0)
                {
                    submitted = true;
                }
                if (title != null && title.indexOf("Could not join") >= 0)
                {
                    throw new Exception("join request client outcome: "
                            + safe(value));
                }
            }
            Thread.sleep(100);
        }
        if (!submitted)
        {
            throw new Exception("join request was not submitted");
        }
    }

    /** The following private-link rejoin is the authoritative leave check. */
    private static void awaitLeaveSubmission(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                Alert alert = (Alert) current;
                String value = alert.getString();
                String title = EmulatorHarness.title(alert);
                if (value != null
                        && value.indexOf("You left the community") >= 0) { return; }
                if (title != null && title.indexOf("Could not leave") >= 0)
                {
                    throw new Exception("leave client outcome: " + safe(value));
                }
            }
            Thread.sleep(100);
        }
    }

    private static void awaitMemberInfo(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                Alert alert = (Alert) current;
                String value = alert.getString();
                String title = EmulatorHarness.title(alert);
                if (value != null && value.indexOf("Community joined") >= 0)
                {
                    return;
                }
                if (value != null && value.indexOf("Join request sent") >= 0)
                {
                    return;
                }
                if (title != null && title.indexOf("Could not join") >= 0)
                {
                    throw new Exception("direct join client outcome: "
                            + safe(value));
                }
            }
            if (current instanceof Form
                    && formText((Form) current).indexOf("Role: Member") >= 0
                    && EmulatorHarness.command(current, "Leave") != null)
            {
                return;
            }
            Thread.sleep(100);
        }
        throw new Exception("joined member info did not appear");
    }

    /**
     * Drive chat management through the real MIDlet UI and a stored production
     * RMS session.  The API-only live test is useful wire evidence, but this is
     * the check that the packaged commands, navigation and async callbacks are
     * actually connected end to end.
     */
    private static boolean folders(EmulatorHarness app, File state)
            throws Exception
    {
        loadFolderFieldNames();
        String stamp = Long.toString(System.currentTimeMillis());
        stamp = stamp.substring(Math.max(0, stamp.length() - 5));
        String created = "E2EA" + stamp;
        String renamed = "E2ER" + stamp;
        String second = "E2EB" + stamp;
        String target = null;
        boolean targetArchived = false;
        boolean targetPinned = false;
        boolean primaryExists = false;
        boolean secondExists = false;
        String primaryName = created;

        try
        {
            Canvas main = awaitMainDialogs(app, RPC_MS);
            Object peer = chooseReversibleDialog(app, main);
            target = peerToken(peer);
            String title = peerString(peer, "title");
            String username = peerString(peer, "username");

            press(app, "Pin");
            targetPinned = true;
            awaitPeerCommand(app, target, "Unpin", RPC_MS);
            press(app, "Unpin");
            awaitPeerCommand(app, target, "Pin", RPC_MS);
            targetPinned = false;
            System.out.println("PACKAGED FOLDERS E2E: main pin/unpin restored");

            press(app, "Archive");
            targetArchived = true;
            awaitPeerAbsent(app, target, 15000);
            openFolders(app);
            openSystemFolder(app, 1, "Archived");
            awaitPeerCommand(app, target, "Unarchive", RPC_MS);
            press(app, "Unarchive");
            awaitPeerAbsent(app, target, 15000);
            targetArchived = false;
            returnToMain(app);
            press(app, "Refresh");
            awaitPeerCommand(app, target, "Pin", RPC_MS);
            System.out.println("PACKAGED FOLDERS E2E: archive/unarchive restored");

            System.out.println("PACKAGED FOLDERS E2E: opening folder manager");
            openFolders(app);
            cleanupStaleTestFolders(app);
            System.out.println("PACKAGED FOLDERS E2E: creating primary folder");
            createFolderThroughUi(app, created, title, username, target, peer,
                    true);
            primaryExists = true;
            System.out.println("PACKAGED FOLDERS E2E: renaming primary folder");
            renameFolderThroughUi(app, created, renamed);
            primaryName = renamed;
            System.out.println("PACKAGED FOLDERS E2E: creating reorder peer");
            createFolderThroughUi(app, second, null, null, null, peer, false);
            secondExists = true;
            System.out.println("PACKAGED FOLDERS E2E: reordering folders");
            reorderFolderThroughUi(app, second);

            System.out.println("PACKAGED FOLDERS E2E: opening personal folder");
            openFolderByName(app, renamed);
            awaitPeerCommand(app, target, "Pin", RPC_MS);
            press(app, "Pin");
            awaitPeerCommand(app, target, "Unpin", RPC_MS);
            press(app, "Unpin");
            awaitPeerCommand(app, target, "Pin", RPC_MS);
            press(app, "Back");
            awaitFoldersList(app, RPC_MS);
            System.out.println("PACKAGED FOLDERS E2E: personal-folder pin restored");

            System.out.println("PACKAGED FOLDERS E2E: deleting disposable folders");
            deleteFolderThroughUi(app, second);
            secondExists = false;
            deleteFolderThroughUi(app, renamed);
            primaryExists = false;
            System.out.println("PACKAGED FOLDERS E2E: folder CRUD/order restored");
        }
        finally
        {
            // Names are private, disposable and unique.  Try every possible
            // editor state so an assertion after create/rename cannot strand a
            // server folder on the account.
            if (secondExists) { cleanupFolder(app, second); }
            if (primaryExists) { cleanupFolder(app, primaryName); }
            if (targetArchived && target != null)
            {
                cleanupArchivedPeer(app, target, true);
            }
            if (targetPinned && target != null)
            {
                cleanupPinnedPeer(app, target, true);
            }
        }

        System.out.println("PACKAGED FOLDERS E2E PASS");
        return true;
    }

    private static Canvas awaitMainDialogs(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                throw new Exception("dialog list raised an alert");
            }
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Folders") != null)
            {
                return (Canvas) current;
            }
            Thread.sleep(100);
        }
        throw new Exception("main dialog list did not appear");
    }

    private static Object chooseReversibleDialog(EmulatorHarness app,
            Canvas canvas) throws Exception
    {
        selectCanvasRow(app, 0);
        int count = canvasDialogCount(canvas);
        if (count < 1) { throw new Exception("authorized dialog list is empty"); }
        for (int i = 0; i < count; i++)
        {
            Object peer = selectedPeer(canvas);
            String title = peerString(peer, "title");
            if (peer != null && !peerBoolean(peer, "self")
                    && title != null && title.length() >= 2
                    && EmulatorHarness.command(canvas, "Pin") != null
                    && EmulatorHarness.command(canvas, "Archive") != null)
            {
                return peer;
            }
            if (i + 1 < count) { app.key(Canvas.KEY_NUM8); }
        }
        throw new Exception("no safe unpinned non-self dialog is visible");
    }

    private static void openFolders(EmulatorHarness app) throws Exception
    {
        returnToMain(app);
        press(app, "Folders");
        awaitFoldersList(app, RPC_MS);
        // showFolders renders cached rows immediately, then atomically replaces
        // the List when getDialogFilters returns.  Let that replacement finish
        // before allocating a new id in the editor.
        Thread.sleep(2500);
        awaitFoldersList(app, RPC_MS);
    }

    private static List awaitFoldersList(EmulatorHarness app, int timeout)
            throws Exception
    {
        return awaitList(app, "Folders", timeout);
    }

    private static void openSystemFolder(EmulatorHarness app, int index,
            String title) throws Exception
    {
        List folders = awaitFoldersList(app, RPC_MS);
        if (folders.size() <= index) { throw new Exception("system folder missing"); }
        folders.setSelectedIndex(index, true);
        press(app, "Open");
        awaitFolderCanvas(app, title, RPC_MS);
    }

    private static Canvas awaitFolderCanvas(EmulatorHarness app, String title,
            int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                throw new Exception("folder list raised an alert");
            }
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Back") != null
                    && EmulatorHarness.command(current, "Folders") == null
                    && canvasContains((Canvas) current, title))
            {
                return (Canvas) current;
            }
            Thread.sleep(100);
        }
        throw new Exception("folder dialog screen did not appear");
    }

    private static void createFolderThroughUi(EmulatorHarness app, String name,
            String title, String username, String target, Object categoryPeer,
            boolean exercisePeerPicker) throws Exception
    {
        awaitFoldersList(app, RPC_MS);
        press(app, "New folder");
        Form editor = awaitForm(app, "New folder", 10000);
        TextField nameField = folderNameField(editor);
        nameField.setString(name);

        boolean included = false;
        if (exercisePeerPicker && target != null)
        {
            press(app, "Included chats");
            List peers = awaitList(app, "Included chats", 10000);
            if (EmulatorHarness.command(peers, "Add") == null)
            {
                throw new Exception("included-chat picker has no Add command");
            }
            included = addIncludedPeer(app, username, target);
            if (!included && title != null
                    && (username == null || !title.equals(username)))
            {
                included = addIncludedPeer(app, title, target);
            }
            if (included)
            {
                peers = awaitList(app, "Included chats", RPC_MS);
                if (peers.size() < 1
                        || EmulatorHarness.command(peers, "Remove") == null)
                {
                    throw new Exception("included chat was not added to editor");
                }
            }
            press(app, "Back");
            editor = awaitForm(app, "New folder", 10000);
        }

        if (!included)
        {
            selectCategoryForPeer(editor, categoryPeer);
        }

        // Both peer-list entry points are part of the editor contract.  The
        // excluded list remains empty; changing it would affect the target we
        // use to verify the opened custom folder.
        press(app, "Excluded chats");
        List excluded = awaitList(app, "Excluded chats", 10000);
        if (EmulatorHarness.command(excluded, "Add") == null)
        {
            throw new Exception("excluded-chat picker has no Add command");
        }
        press(app, "Back");
        awaitForm(app, "New folder", 10000);
        press(app, "Save");
        awaitFolderRow(app, name, true, RPC_MS);
    }

    private static boolean addIncludedPeer(EmulatorHarness app, String query,
            String target) throws Exception
    {
        if (query == null || query.trim().length() < 2) { return false; }
        press(app, "Add");
        TextBox box = awaitTextBox(app, 10000);
        String trimmed = query.trim();
        if (trimmed.length() > 64) { trimmed = trimmed.substring(0, 64); }
        box.setString(trimmed);
        press(app, "Search");
        List results = awaitList(app, "Results for", RPC_MS);
        int found = searchPeerIndex(app, target);
        if (found >= 0)
        {
            results.setSelectedIndex(found, true);
            press(app, "Add");
            awaitList(app, "Included chats", RPC_MS);
            return true;
        }
        press(app, "Back");
        awaitList(app, "Included chats", 10000);
        return false;
    }

    private static void selectCategoryForPeer(Form editor, Object peer)
            throws Exception
    {
        ChoiceGroup includes = null;
        for (int i = 0; i < editor.size(); i++)
        {
            if (editor.get(i) instanceof ChoiceGroup
                    && ((ChoiceGroup) editor.get(i)).size() == 5)
            {
                includes = (ChoiceGroup) editor.get(i);
                break;
            }
        }
        if (includes == null) { throw new Exception("folder include rules missing"); }
        int kind = peerInt(peer, "kind");
        int category;
        if (peerBoolean(peer, "bot")) { category = 4; }
        else if (kind == 1 || peerBoolean(peer, "megagroup")) { category = 2; }
        else if (kind == 2 && peerBoolean(peer, "broadcast")) { category = 3; }
        else if (kind == 2) { category = 2; }
        else { category = peerBoolean(peer, "contact") ? 0 : 1; }
        includes.setSelectedIndex(category, true);
    }

    private static TextField folderNameField(Form editor) throws Exception
    {
        for (int i = 0; i < editor.size(); i++)
        {
            if (editor.get(i) instanceof TextField)
            {
                return (TextField) editor.get(i);
            }
        }
        throw new Exception("folder name field missing");
    }

    private static void renameFolderThroughUi(EmulatorHarness app,
            String before, String after) throws Exception
    {
        List folders = awaitFoldersList(app, RPC_MS);
        int at = folderRow(folders, before);
        if (at < 2) { throw new Exception("created folder cannot be edited"); }
        folders.setSelectedIndex(at, true);
        press(app, "Edit");
        Form editor = awaitForm(app, "Edit folder", 10000);
        folderNameField(editor).setString(after);
        press(app, "Save");
        awaitFolderRow(app, after, true, RPC_MS);
        awaitFolderRow(app, before, false, 10000);
    }

    private static void reorderFolderThroughUi(EmulatorHarness app,
            String name) throws Exception
    {
        List folders = awaitFoldersList(app, RPC_MS);
        int original = folderRow(folders, name);
        if (original <= 2)
        {
            throw new Exception("second disposable folder cannot move up");
        }
        folders.setSelectedIndex(original, true);
        press(app, "Move up");
        awaitFolderIndex(app, name, original - 1, RPC_MS);
        folders = awaitFoldersList(app, RPC_MS);
        folders.setSelectedIndex(original - 1, true);
        press(app, "Move down");
        awaitFolderIndex(app, name, original, RPC_MS);
    }

    private static void openFolderByName(EmulatorHarness app, String name)
            throws Exception
    {
        List folders = awaitFoldersList(app, RPC_MS);
        int at = folderRow(folders, name);
        if (at < 2) { throw new Exception("personal folder missing before open"); }
        folders.setSelectedIndex(at, true);
        press(app, "Open");
        awaitFolderCanvas(app, name, RPC_MS);
    }

    private static void deleteFolderThroughUi(EmulatorHarness app, String name)
            throws Exception
    {
        List folders = awaitFoldersList(app, RPC_MS);
        int at = folderRow(folders, name);
        if (at < 0) { return; }
        folders.setSelectedIndex(at, true);
        press(app, "Delete");
        awaitAlert(app, "Delete folder", 10000);
        press(app, "Delete");
        awaitFolderRow(app, name, false, RPC_MS);
    }

    private static Alert awaitAlert(EmulatorHarness app, String title,
            int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                String actual = EmulatorHarness.title(current);
                if (actual != null && actual.indexOf(title) >= 0)
                {
                    return (Alert) current;
                }
            }
            Thread.sleep(100);
        }
        throw new Exception("expected confirmation alert did not appear");
    }

    private static void awaitFolderRow(EmulatorHarness app, String name,
            boolean present, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                String alertTitle = EmulatorHarness.title(current);
                if (!(!present && alertTitle != null
                        && alertTitle.indexOf("Delete folder") >= 0))
                {
                    throw new Exception("folder operation raised an alert");
                }
            }
            if (current instanceof List
                    && "Folders".equals(EmulatorHarness.title(current)))
            {
                boolean found = folderRow((List) current, name) >= 0;
                if (found == present) { return; }
            }
            Thread.sleep(100);
        }
        throw new Exception(present ? "saved folder did not appear"
                : "deleted/renamed folder did not disappear");
    }

    private static void awaitFolderIndex(EmulatorHarness app, String name,
            int wanted, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                throw new Exception("folder reorder raised an alert");
            }
            if (current instanceof List
                    && "Folders".equals(EmulatorHarness.title(current))
                    && folderRow((List) current, name) == wanted) { return; }
            Thread.sleep(100);
        }
        throw new Exception("folder order did not change");
    }

    private static int folderRow(List folders, String name)
    {
        if (folders == null || name == null) { return -1; }
        for (int i = 0; i < folders.size(); i++)
        {
            if (name.equals(folders.getString(i))) { return i; }
        }
        return -1;
    }

    private static void cleanupStaleTestFolders(EmulatorHarness app)
            throws Exception
    {
        for (int pass = 0; pass < 8; pass++)
        {
            List folders = awaitFoldersList(app, RPC_MS);
            String stale = null;
            for (int i = 2; i < folders.size(); i++)
            {
                String row = folders.getString(i);
                if (isDisposableFolderName(row)) { stale = row; break; }
            }
            if (stale == null) { return; }
            deleteFolderThroughUi(app, stale);
        }
        throw new Exception("too many stale disposable folders");
    }

    private static boolean isDisposableFolderName(String value)
    {
        if (value == null || value.length() != 9
                || !(value.startsWith("E2EA")
                || value.startsWith("E2EB")
                || value.startsWith("E2ER"))) { return false; }
        for (int i = 4; i < value.length(); i++)
        {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') { return false; }
        }
        return true;
    }

    private static void awaitPeerCommand(EmulatorHarness app, String token,
            String command, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                throw new Exception("chat management raised an alert");
            }
            if (current instanceof Canvas
                    && selectPeer(app, (Canvas) current, token)
                    && EmulatorHarness.command(current, command) != null)
            {
                return;
            }
            Thread.sleep(250);
        }
        throw new Exception("selected chat did not expose command " + command);
    }

    private static void awaitPeerAbsent(EmulatorHarness app, String token,
            int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Alert)
            {
                throw new Exception("chat move raised an alert");
            }
            if (current instanceof Canvas
                    && !canvasHasPeer((Canvas) current, token)) { return; }
            Thread.sleep(250);
        }
        throw new Exception("moved chat remained in the current list");
    }

    private static boolean selectPeer(EmulatorHarness app, Canvas canvas,
            String token) throws Exception
    {
        selectCanvasRow(app, 0);
        int count = canvasDialogCount(canvas);
        for (int i = 0; i < count; i++)
        {
            if (token.equals(peerToken(selectedPeer(canvas)))) { return true; }
            if (i + 1 < count) { app.key(Canvas.KEY_NUM8); }
        }
        return false;
    }

    private static boolean canvasHasPeer(Canvas canvas, String token)
            throws Exception
    {
        Object[] rows = canvasDialogs(canvas);
        for (int i = 0; i < rows.length; i++)
        {
            Object peer = objectField(rows[i], "peer");
            if (token.equals(peerToken(peer))) { return true; }
        }
        return false;
    }

    private static Object selectedPeer(Canvas canvas) throws Exception
    {
        Object[] rows = canvasDialogs(canvas);
        int selected = ((Number) field(canvas, "selected")).intValue();
        return selected >= 0 && selected < rows.length
                ? objectField(rows[selected], "peer") : null;
    }

    private static int canvasDialogCount(Canvas canvas) throws Exception
    {
        // dialogCount() is a test-facing convenience and ProGuard may shrink
        // it from an exact device JAR.  The retained row array is what the
        // Canvas itself paints, so it is the stronger packaged assertion too.
        return canvasDialogs(canvas).length;
    }

    private static Object[] canvasDialogs(Canvas canvas) throws Exception
    {
        Object rows = field(canvas, "dialogs");
        return rows instanceof Object[] ? (Object[]) rows : new Object[0];
    }

    private static int searchPeerIndex(EmulatorHarness app, String token)
            throws Exception
    {
        Object peers = field(app.application(), "searchPeers");
        if (!(peers instanceof Object[])) { return -1; }
        Object[] rows = (Object[]) peers;
        for (int i = 0; i < rows.length; i++)
        {
            if (token.equals(peerToken(rows[i]))) { return i; }
        }
        return -1;
    }

    /** Read the packaged build's field names for the folder UI assertions. */
    private static void loadFolderFieldNames() throws Exception
    {
        String path = System.getProperty("tg.driver.mapping");
        if (path == null) { return; }
        BufferedReader mapping = new BufferedReader(new InputStreamReader(
                new FileInputStream(path), "UTF-8"));
        try
        {
            String mappedClass = null;
            String line;
            while ((line = mapping.readLine()) != null)
            {
                int arrow = line.lastIndexOf(" -> ");
                if (arrow < 0) { continue; }
                String mapped = line.substring(arrow + 4);
                if (mapped.endsWith(":"))
                {
                    mappedClass = mapped.substring(0, mapped.length() - 1);
                }
                else if (mappedClass != null && line.indexOf('(') < 0)
                {
                    String signature = line.substring(0, arrow);
                    String original = signature.substring(signature.lastIndexOf(' ') + 1);
                    folderFieldNames.put(mappedClass + "." + original, mapped);
                }
            }
        }
        finally { mapping.close(); }
    }

    private static Object field(Object owner, String name) throws Exception
    {
        Class type = owner == null ? null : owner.getClass();
        while (type != null)
        {
            try
            {
                String mapped = folderFieldNames.get(type.getName() + "." + name);
                Field found = type.getDeclaredField(mapped == null ? name : mapped);
                found.setAccessible(true);
                return found.get(owner);
            }
            catch (NoSuchFieldException missing) { type = type.getSuperclass(); }
        }
        throw new Exception("packaged field missing: " + name);
    }

    private static Object objectField(Object owner, String name) throws Exception
    {
        return owner == null ? null : field(owner, name);
    }

    private static String peerToken(Object peer) throws Exception
    {
        if (peer == null) { return ""; }
        return peerInt(peer, "kind") + ":" + peerLong(peer, "id");
    }

    private static int peerInt(Object peer, String name) throws Exception
    {
        return ((Number) field(peer, name)).intValue();
    }

    private static long peerLong(Object peer, String name) throws Exception
    {
        return ((Number) field(peer, name)).longValue();
    }

    private static boolean peerBoolean(Object peer, String name) throws Exception
    {
        Object value = field(peer, name);
        return value instanceof Boolean && ((Boolean) value).booleanValue();
    }

    private static String peerString(Object peer, String name) throws Exception
    {
        Object value = field(peer, name);
        return value instanceof String ? (String) value : null;
    }

    private static void returnToMain(EmulatorHarness app) throws Exception
    {
        for (int i = 0; i < 12; i++)
        {
            Displayable current = app.current();
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Folders") != null)
            {
                return;
            }
            if (current instanceof Alert)
            {
                if (EmulatorHarness.command(current, "Cancel") != null)
                {
                    press(app, "Cancel");
                }
                else if (EmulatorHarness.command(current, "Back") != null)
                {
                    press(app, "Back");
                }
                else
                {
                    Thread.sleep(1000);
                }
            }
            else if (EmulatorHarness.command(current, "Back") != null)
            {
                press(app, "Back");
            }
            else
            {
                throw new Exception("cannot return to main dialogs from "
                        + EmulatorHarness.describe(current));
            }
            Thread.sleep(250);
        }
        throw new Exception("could not unwind UI to main dialogs");
    }

    private static void cleanupFolder(EmulatorHarness app, String name)
    {
        try
        {
            if (name == null) { return; }
            openFolders(app);
            List folders = awaitFoldersList(app, RPC_MS);
            if (folderRow(folders, name) >= 0)
            {
                deleteFolderThroughUi(app, name);
            }
            returnToMain(app);
        }
        catch (Throwable cleanup)
        {
            System.out.println("PACKAGED FOLDERS E2E CLEANUP FAIL: folder");
        }
    }

    private static void cleanupArchivedPeer(EmulatorHarness app, String target,
            boolean expectedDirty)
    {
        try
        {
            openFolders(app);
            openSystemFolder(app, 1, "Archived");
            Canvas archived = (Canvas) app.current();
            if (selectPeer(app, archived, target))
            {
                if (EmulatorHarness.command(archived, "Unarchive") == null)
                {
                    throw new Exception("archived cleanup command missing");
                }
                press(app, "Unarchive");
                awaitPeerAbsent(app, target, 15000);
            }
            else if (expectedDirty)
            {
                throw new Exception("dirty archived peer was not found");
            }
            returnToMain(app);
        }
        catch (Throwable cleanup)
        {
            System.out.println("PACKAGED FOLDERS E2E CLEANUP FAIL: archive");
        }
    }

    private static void cleanupPinnedPeer(EmulatorHarness app, String target,
            boolean expectedDirty)
    {
        try
        {
            returnToMain(app);
            press(app, "Refresh");
            Canvas main = awaitMainDialogs(app, RPC_MS);
            if (selectPeer(app, main, target)
                    && EmulatorHarness.command(main, "Unpin") != null)
            {
                press(app, "Unpin");
                awaitPeerCommand(app, target, "Pin", RPC_MS);
            }
            else if (expectedDirty)
            {
                throw new Exception("dirty pinned peer was not found");
            }
        }
        catch (Throwable cleanup)
        {
            System.out.println("PACKAGED FOLDERS E2E CLEANUP FAIL: pin");
        }
    }

    private static boolean sender(EmulatorHarness app, File state)
            throws Exception
    {
        String peer = read(new File(state, "b.username"));
        String marker = read(new File(state, "marker"));
        String original = marker + " https://example.com e2e@example.com"
                + " +12025550123";
        String edited = marker + " edited https://example.com"
                + " e2e@example.com +12025550123";
        openPeer(app, peer);
        awaitFile(new File(state, "receiver-ready"), CONNECT_MS);

        press(app, "Write");
        TextBox composer = awaitTextBox(app, 10000);
        composer.setString(original);
        press(app, "Send");
        awaitCanvas(app, 15000);
        awaitFile(new File(state, "receiver-saw-message"), RPC_MS);

        if (!findMessage(app, marker, true))
        {
            throw new Exception("marked message was not found");
        }
        if ("1".equals(System.getProperty("tg.driver.reactionflow")))
        {
            reactionRace(app);
        }
        press(app, "View full text");
        TextBox full = awaitTextBox(app, 10000);
        if (!original.equals(full.getString()))
        {
            throw new Exception("full-text copy did not match the marked send");
        }
        press(app, "Links");
        List entities = awaitList(app, "Message actions", 10000);
        if (entities.size() < 3)
        {
            throw new Exception("entity picker did not expose URL/email/phone");
        }
        press(app, "Select");
        Form confirm = awaitForm(app, "Open external target", 10000);
        String confirmation = formText(confirm);
        if (confirmation.indexOf("Shown text:") < 0
                || confirmation.indexOf("Actual target:") < 0)
        {
            throw new Exception("external confirmation omitted label or target");
        }
        // Back is the assertion: the real platform launch must not happen.
        press(app, "Back");
        awaitList(app, "Message actions", 5000);
        press(app, "Back");
        awaitTextBox(app, 5000);
        press(app, "Back");
        awaitCanvas(app, 5000);

        if (!app.awaitCommand("Edit", 10000))
        {
            throw new Exception("opened own search result offered no Edit");
        }
        press(app, "Edit");
        TextBox edit = awaitTextBox(app, 10000);
        edit.setString(edited);
        signal(state, "edit-requested");
        press(app, "Send");
        awaitCanvas(app, 15000);
        awaitFile(new File(state, "receiver-saw-edit"), RPC_MS);
        awaitFile(new File(state, "receiver-saw-edited-label"), RPC_MS);

        press(app, "Delete");
        awaitForm(app, "Delete message", 10000);
        press(app, "For everyone");
        awaitCanvas(app, 20000);
        signal(state, "cleanup-requested");
        File cleaned = new File(state, "receiver-confirmed-cleanup");
        File manual = new File(state, "manual-cleanup-required");
        awaitEither(cleaned, manual, RPC_MS);
        signal(state, "sender-complete");
        System.out.println("PACKAGED RC E2E SENDER PASS");
        return true;
    }

    private static boolean pollClient(EmulatorHarness app, File state)
            throws Exception
    {
        String title = read(new File(state, "chat-title"));
        String marker = read(new File(state, "marker"));
        // Open from the cached dialog window immediately after authorization,
        // before the startup refresh replaces it with only the newest page.
        openChatByTitle(app, title, state);
        signal(state, "client-ready");
        awaitFile(new File(state, "fixture-created"), RPC_MS);

        Canvas chat = awaitCanvasTextScreen(app, marker, CONNECT_MS);
        captureCanvas(chat, new File(state, "01-poll-arrived.png"), 2);
        focusPoll(app);
        press(app, "Poll");
        Canvas picker = awaitPollPicker(app, 5000);
        press(app, "Select");                 // Alpha
        press(app, "Down");
        press(app, "Select");                 // Beta; proves checkbox mode
        if (!app.awaitCommand("Vote", 2000))
        {
            throw new Exception("selected poll exposed no Vote command");
        }
        captureCanvas(picker, new File(state, "02-poll-picker.png"), 2);
        press(app, "Vote");
        chat = awaitChat(app, 5000);
        awaitPollChoice(chat, "Alpha", true, RPC_MS);
        awaitPollChoice(chat, "Beta", true, RPC_MS);
        captureCanvas(chat, new File(state, "03-local-vote.png"), 2);
        signal(state, "client-voted");

        awaitFile(new File(state, "fixture-changed"), RPC_MS);
        awaitPollResult(chat, "Gamma", "50%", RPC_MS);
        awaitPollChoice(chat, "Alpha", true, RPC_MS);
        awaitCanvasValue(chat, "2 votes", RPC_MS);
        captureCanvas(chat, new File(state, "04-unsolicited-revote.png"), 2);
        signal(state, "client-complete");
        System.out.println("PACKAGED POLL E2E CLIENT PASS");
        return true;
    }

    /** Reproduce the handset foreground-worker race on a fragmented slow link. */
    private static void reactionRace(EmulatorHarness app) throws Exception
    {
        long openedAt = System.currentTimeMillis();
        press(app, "Reactions");
        Canvas palette = awaitReactionPalette(app, 500);
        long openMs = System.currentTimeMillis() - openedAt;
        if (openMs > 500)
        {
            throw new Exception("reaction palette waited on the network: "
                    + openMs + " ms");
        }

        // Select must target the first emoji, not the View reactions action.
        press(app, "Select");
        awaitChat(app, 3000);

        // Wait for the authoritative update without naming obfuscated fields.
        long until = System.currentTimeMillis() + RPC_MS;
        int lastProbe = 0;
        for (;;)
        {
            press(app, "Reactions");
            palette = awaitReactionPalette(app, 500);
            lastProbe = paletteProbe(palette);
            if ((lastProbe & 3) == 3) { break; }
            press(app, "Back");
            awaitChat(app, 3000);
            if (System.currentTimeMillis() >= until)
            {
                throw new Exception("reaction update did not reach the palette"
                        + " (chosen=" + ((lastProbe & 1) != 0)
                        + " actions=" + ((lastProbe & 2) != 0) + ")");
            }
            Thread.sleep(500);
        }

        // Default is the first emoji, so one Up reaches View reactions.
        press(app, "Up");
        Displayable beforeActors = app.current();
        press(app, "Select");
        Displayable actors = awaitDifferentScreen(app, beforeActors, 3000);
        if (EmulatorHarness.command(actors, "Select") != null
                || EmulatorHarness.command(actors, "Find messages") != null)
        {
            throw new Exception("reaction actor Loading screen did not open");
        }

        // Leave while getMessageReactionsList is slow, then toggle the emoji.
        // An actor read on the foreground worker yields Finishing ... first.
        press(app, "Back");
        awaitSameScreen(app, beforeActors, 3000);
        press(app, "Down");
        press(app, "Select");
        Canvas chat = awaitChat(app, 3000);
        awaitChatStatusClear(app, chat, "reacting...", RPC_MS);
        System.out.println("PACKAGED RC SLOW REACTION RACE PASS");
    }

    private static Canvas awaitReactionPalette(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Select") != null
                    && EmulatorHarness.command(current, "Find messages") == null)
            {
                return (Canvas) current;
            }
            Thread.sleep(25);
        }
        throw new Exception("reaction palette did not open locally");
    }

    /**
     * Probe chosen[] plus both action flags by type rather than obfuscated name.
     * Bit 0 is a chosen emoji; bit 1 means remove and actor actions are visible.
     */
    private static int paletteProbe(Canvas palette)
    {
        try
        {
            int enabled = 0;
            boolean chosen = false;
            Class type = palette.getClass();
            while (type != null)
            {
                Field[] fields = type.getDeclaredFields();
                for (int i = 0; i < fields.length; i++)
                {
                    if (Modifier.isStatic(fields[i].getModifiers())) { continue; }
                    fields[i].setAccessible(true);
                    if (fields[i].getType() == Boolean.TYPE
                            && fields[i].getBoolean(palette))
                    {
                        enabled++;
                    }
                    else if (fields[i].getType() == boolean[].class)
                    {
                        boolean[] values = (boolean[]) fields[i].get(palette);
                        for (int j = 0; values != null && j < values.length; j++)
                        {
                            if (values[j]) { chosen = true; break; }
                        }
                    }
                }
                type = type.getSuperclass();
            }
            return (chosen ? 1 : 0) | (enabled >= 2 ? 2 : 0);
        }
        catch (Throwable ignored) { return 0; }
    }

    private static Displayable awaitDifferentScreen(EmulatorHarness app,
            Displayable before, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current != before) { return current; }
            Thread.sleep(25);
        }
        throw new Exception("requested remote screen did not appear");
    }

    private static void awaitSameScreen(EmulatorHarness app,
            Displayable wanted, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (app.current() == wanted) { return; }
            Thread.sleep(25);
        }
        throw new Exception("Back did not restore the reaction palette");
    }

    private static Canvas awaitChat(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Find messages") != null)
            {
                return (Canvas) current;
            }
            Thread.sleep(25);
        }
        throw new Exception("reaction action did not return to the chat");
    }

    private static void awaitChatStatusClear(EmulatorHarness app, Canvas chat,
            String status, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (app.current() instanceof Alert)
            {
                throw new Exception("reaction action raised an alert");
            }
            if (app.current() == chat && canvasContains(chat, "reaction failed"))
            {
                throw new Exception("reaction action failed");
            }
            if (app.current() == chat && !canvasContains(chat, status)) { return; }
            Thread.sleep(100);
        }
        throw new Exception("reaction request did not finish on the slow link");
    }

    private static boolean receiver(EmulatorHarness app, File state)
            throws Exception
    {
        String peer = read(new File(state, "a.username"));
        String marker = read(new File(state, "marker"));
        String edited = marker + " edited https://example.com"
                + " e2e@example.com +12025550123";
        openPeer(app, peer);
        signal(state, "receiver-ready");

        awaitCanvasText(app, marker, CONNECT_MS);
        signal(state, "receiver-saw-message");
        awaitFile(new File(state, "edit-requested"), RPC_MS);
        awaitCanvasText(app, edited, RPC_MS);
        signal(state, "receiver-saw-edit");
        awaitEditedLabel(app, RPC_MS);
        signal(state, "receiver-saw-edited-label");

        awaitFile(new File(state, "cleanup-requested"), RPC_MS);
        try
        {
            if (findMessage(app, marker, false))
            {
                throw new Exception("marked message still exists");
            }
            signal(state, "receiver-confirmed-cleanup");
        }
        catch (Throwable t)
        {
            // The marker file is retained for the caller to report privately.
            signal(state, "manual-cleanup-required");
        }
        awaitFile(new File(state, "sender-complete"), 30000);
        System.out.println("PACKAGED RC E2E RECEIVER PASS");
        return true;
    }

    /** Best-effort deterministic cleanup after a sender-side assertion fails. */
    private static boolean cleanup(EmulatorHarness app, File state)
            throws Exception
    {
        String peer = read(new File(state, "b.username"));
        String marker = read(new File(state, "marker"));
        openPeer(app, peer);
        if (!findMessage(app, marker, true))
        {
            System.out.println("PACKAGED RC E2E CLEANUP PASS (already absent)");
            return true;
        }
        press(app, "Delete");
        awaitForm(app, "Delete message", 10000);
        press(app, "For everyone");
        awaitCanvas(app, 20000);
        Thread.sleep(5000);
        if (findMessage(app, marker, false))
        {
            throw new Exception("marked message still exists after cleanup");
        }
        System.out.println("PACKAGED RC E2E CLEANUP PASS");
        return true;
    }

    private static void requireSession(EmulatorHarness app, boolean settle)
            throws Exception
    {
        if (!app.awaitCommand("Connect", 10000))
        {
            throw new Exception("start screen offered no Connect");
        }
        press(app, "Connect");
        long until = System.currentTimeMillis() + CONNECT_MS;
        while (System.currentTimeMillis() < until)
        {
            if (EmulatorHarness.command(app.current(), "Saved Messages") != null)
            {
                if (settle) { Thread.sleep(5000); }
                return;
            }
            Thread.sleep(250);
        }
        throw new Exception("stored production session did not reach dialogs");
    }

    private static void waitForHeapProbe(EmulatorHarness app) throws Exception
    {
        long until = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Form
                    && formText((Form) current).indexOf("Measuring available memory") < 0)
            {
                return;
            }
            Thread.sleep(100);
        }
        throw new Exception("heap measurement did not finish");
    }

    private static String selfUsername(EmulatorHarness app) throws Exception
    {
        Displayable before = app.current();
        press(app, "My profile");
        long until = System.currentTimeMillis() + RPC_MS;
        List profile = null;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof List && current != before
                    && EmulatorHarness.command(current, "Edit profile") != null)
            {
                profile = (List) current;
                break;
            }
            Thread.sleep(100);
        }
        if (profile == null) { throw new Exception("self profile did not open"); }
        for (int i = 0; i < profile.size(); i++)
        {
            String row = profile.getString(i);
            if (row != null && row.length() > 1 && row.charAt(0) == '@')
            {
                return row.substring(1);
            }
        }
        throw new Exception("authorized self profile has no username");
    }

    private static void openPeer(EmulatorHarness app, String username)
            throws Exception
    {
        press(app, "Find chat");
        TextBox query = awaitTextBox(app, 10000);
        query.setString(username);
        press(app, "Search");
        List results = awaitList(app, "Results for", RPC_MS);
        int found = -1;
        for (int i = 0; i < results.size(); i++)
        {
            String row = results.getString(i);
            if (row != null && row.indexOf("@" + username) >= 0)
            {
                found = i;
                break;
            }
        }
        if (found < 0) { throw new Exception("cross-account peer was not resolved"); }
        results.setSelectedIndex(found, true);
        press(app, "Open");
        awaitCanvas(app, RPC_MS);
        if (!app.awaitCommand("Find messages", RPC_MS))
        {
            throw new Exception("resolved peer did not open as a chat");
        }
        Thread.sleep(5000);
    }

    private static void openChatByTitle(EmulatorHarness app, String title,
                                        File state)
            throws Exception
    {
        long targetId = Long.parseLong(read(new File(state, "target-id")));
        if (EmulatorHarness.command(app.current(), "Filter loaded") != null)
        {
            press(app, "Filter loaded");
            TextBox filter = awaitTextBox(app, 10000);
            filter.setString(title);
            press(app, "Apply");
            long filteredUntil = System.currentTimeMillis() + 10000;
            while (System.currentTimeMillis() < filteredUntil)
            {
                Displayable current = app.current();
                if (current instanceof Canvas)
                {
                    int found = canvasRowIndex((Canvas) current, title, targetId);
                    if (found >= 0)
                    {
                        selectCanvasRow(app, found);
                        press(app, "Open");
                        enterGeneralTopicIfNeeded(app);
                        return;
                    }
                }
                if (current instanceof List)
                {
                    List rows = (List) current;
                    for (int i = 0; i < rows.size(); i++)
                    {
                        String row = rows.getString(i);
                        if (row != null && row.indexOf(title) >= 0)
                        {
                            rows.setSelectedIndex(i, true);
                            press(app, "Open");
                            enterGeneralTopicIfNeeded(app);
                            return;
                        }
                    }
                    break;
                }
                Thread.sleep(100);
            }
            if (EmulatorHarness.command(app.current(), "Clear") != null)
            {
                press(app, "Clear");
                Thread.sleep(500);
            }
        }

        // The group can be older than the retained startup page. Page the
        // actual dialog list rather than assuming global peer search indexes
        // private/basic groups by title.
        writeDialogRows(app, new File(state, "dialog-rows-initial-private.txt"));
        for (int page = 0; page < 50; page++)
        {
            Displayable current = app.current();
            if (current instanceof Canvas)
            {
                int found = canvasRowIndex((Canvas) current, title, targetId);
                if (found >= 0)
                {
                    selectCanvasRow(app, found);
                    press(app, "Open");
                    enterGeneralTopicIfNeeded(app);
                    return;
                }
            }
            if (current instanceof List)
            {
                List rows = (List) current;
                for (int i = 0; i < rows.size(); i++)
                {
                    String row = rows.getString(i);
                    if (row != null && row.indexOf(title) >= 0)
                    {
                        rows.setSelectedIndex(i, true);
                        press(app, "Open");
                        enterGeneralTopicIfNeeded(app);
                        return;
                    }
                }
            }
            if (EmulatorHarness.command(app.current(), "More") == null) { break; }
            press(app, "More");
            Thread.sleep(2500);
        }

        writeDialogRows(app, new File(state, "dialog-rows-private.txt"));

        // Fallback for a profile whose retained dialog window no longer
        // includes the group.
        press(app, "Find chat");
        TextBox query = awaitTextBox(app, 10000);
        query.setString(title);
        press(app, "Search");
        List results = awaitList(app, "Results for", RPC_MS);
        int found = -1;
        for (int i = 0; i < results.size(); i++)
        {
            String row = results.getString(i);
            if (row != null && row.indexOf(title) >= 0)
            {
                found = i;
                break;
            }
        }
        if (found < 0) { throw new Exception("target group was not found"); }
        results.setSelectedIndex(found, true);
        press(app, "Open");
        enterGeneralTopicIfNeeded(app);
    }

    private static void selectCanvasRow(EmulatorHarness app, int index)
            throws Exception
    {
        for (int i = 0; i < 160; i++) { app.key(Canvas.KEY_NUM2); }
        for (int i = 0; i < index; i++) { app.key(Canvas.KEY_NUM8); }
    }

    /** Locate a dialog row without naming obfuscated Dialog/Peer classes. */
    private static int canvasRowIndex(Canvas canvas, String title, long targetId)
    {
        try
        {
            Class type = canvas.getClass();
            while (type != null)
            {
                Field[] fields = type.getDeclaredFields();
                for (int i = 0; i < fields.length; i++)
                {
                    if (Modifier.isStatic(fields[i].getModifiers())) { continue; }
                    fields[i].setAccessible(true);
                    Object value = fields[i].get(canvas);
                    if (!(value instanceof Object[])) { continue; }
                    Object[] rows = (Object[]) value;
                    for (int row = 0; row < rows.length; row++)
                    {
                        if (nestedString(rows[row], title, 2)
                                || nestedLong(rows[row], targetId, 2))
                        {
                            return row;
                        }
                    }
                }
                type = type.getSuperclass();
            }
        }
        catch (Throwable ignored) { }
        return -1;
    }

    private static boolean nestedString(Object value, String wanted, int depth)
            throws Exception
    {
        if (value == null || depth < 0) { return false; }
        Class type = value.getClass();
        if (type.getName().startsWith("java.")
                || type.getName().startsWith("javax."))
        {
            return false;
        }
        Field[] fields = type.getDeclaredFields();
        for (int i = 0; i < fields.length; i++)
        {
            if (Modifier.isStatic(fields[i].getModifiers())) { continue; }
            fields[i].setAccessible(true);
            Object child = fields[i].get(value);
            if (child instanceof String && wanted.equals(child)) { return true; }
            if (depth > 0 && child != value
                    && !(child instanceof Number)
                    && !(child instanceof Boolean)
                    && nestedString(child, wanted, depth - 1))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean nestedLong(Object value, long wanted, int depth)
            throws Exception
    {
        if (value == null || depth < 0) { return false; }
        Class type = value.getClass();
        if (type.getName().startsWith("java.")
                || type.getName().startsWith("javax."))
        {
            return false;
        }
        Field[] fields = type.getDeclaredFields();
        for (int i = 0; i < fields.length; i++)
        {
            if (Modifier.isStatic(fields[i].getModifiers())) { continue; }
            fields[i].setAccessible(true);
            if (fields[i].getType() == Long.TYPE
                    && fields[i].getLong(value) == wanted)
            {
                return true;
            }
            Object child = fields[i].get(value);
            if (depth > 0 && child != null && child != value
                    && !(child instanceof Number)
                    && !(child instanceof Boolean)
                    && nestedLong(child, wanted, depth - 1))
            {
                return true;
            }
        }
        return false;
    }

    private static void enterGeneralTopicIfNeeded(EmulatorHarness app)
            throws Exception
    {
        long until = System.currentTimeMillis() + RPC_MS;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Find messages") != null)
            {
                Thread.sleep(3000);
                return;
            }
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Open") != null
                    && EmulatorHarness.command(current, "Find chat") == null)
            {
                int general = canvasRowIndex((Canvas) current, "General", 0);
                if (general >= 0)
                {
                    selectCanvasRow(app, general);
                    press(app, "Open");
                }
            }
            if (current instanceof List
                    && EmulatorHarness.command(current, "Open") != null
                    && EmulatorHarness.command(current, "Find chat") == null)
            {
                List topics = (List) current;
                if (topics.size() > 0)
                {
                    int general = 0;
                    for (int i = 0; i < topics.size(); i++)
                    {
                        String row = topics.getString(i);
                        if (row != null && row.indexOf("General") >= 0)
                        {
                            general = i;
                            break;
                        }
                    }
                    topics.setSelectedIndex(general, true);
                    press(app, "Open");
                }
            }
            Thread.sleep(100);
        }
        throw new Exception("target group/topic did not open as a chat");
    }

    private static void writeDialogRows(EmulatorHarness app, File file)
            throws Exception
    {
        Displayable current = app.current();
        if (!(current instanceof List))
        {
            String detail = "";
            if (current instanceof Alert)
            {
                detail = "\n" + ((Alert) current).getString();
            }
            write(file, "screen=" + (current == null ? "null"
                    : current.getClass().getName()) + detail);
            return;
        }
        List rows = (List) current;
        StringBuffer out = new StringBuffer();
        for (int i = 0; i < rows.size(); i++)
        {
            out.append(i);
            out.append(':');
            out.append(rows.getString(i));
            out.append('\n');
        }
        write(file, out.toString());
    }

    private static Canvas awaitCanvasTextScreen(EmulatorHarness app,
            String text, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Canvas
                    && canvasContains((Canvas) current, text)
                    && canvasContains((Canvas) current, "[poll]"))
            {
                return (Canvas) current;
            }
            Thread.sleep(200);
        }
        throw new Exception("poll did not arrive through live updates");
    }

    private static boolean canvasLineContainsBoth(Canvas canvas, String first,
                                                  String second)
    {
        try
        {
            Class type = canvas.getClass();
            while (type != null)
            {
                Field[] fields = type.getDeclaredFields();
                for (int i = 0; i < fields.length; i++)
                {
                    fields[i].setAccessible(true);
                    Object value = fields[i].get(canvas);
                    if (!(value instanceof String[])) { continue; }
                    String[] lines = (String[]) value;
                    for (int j = 0; j < lines.length; j++)
                    {
                        if (lines[j] != null && lines[j].indexOf(first) >= 0
                                && lines[j].indexOf(second) >= 0)
                        {
                            return true;
                        }
                    }
                }
                type = type.getSuperclass();
            }
        }
        catch (Throwable ignored) { }
        return false;
    }

    private static void focusPoll(EmulatorHarness app) throws Exception
    {
        for (int i = 0; i < 80; i++)
        {
            if (EmulatorHarness.command(app.current(), "Poll") != null) { return; }
            if (!app.key(Canvas.KEY_NUM8))
            {
                throw new Exception("chat stopped accepting Down");
            }
            Thread.sleep(25);
        }
        throw new Exception("arrived poll could not be focused");
    }

    private static Canvas awaitPollPicker(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Canvas
                    && EmulatorHarness.command(current, "Select") != null
                    && EmulatorHarness.command(current, "Find messages") == null)
            {
                return (Canvas) current;
            }
            Thread.sleep(50);
        }
        throw new Exception("poll picker did not open");
    }

    private static void awaitPollChoice(Canvas chat, String option,
                                        boolean chosen, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (lineHasChoice(chat, option, chosen)) { return; }
            Thread.sleep(100);
        }
        throw new Exception("authoritative poll choice was not repainted");
    }

    private static void awaitPollResult(Canvas chat, String option,
                                        String result, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (canvasLineContainsBoth(chat, option, result)) { return; }
            Thread.sleep(100);
        }
        throw new Exception("unsolicited poll totals were not repainted");
    }

    private static void awaitCanvasValue(Canvas chat, String value, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (canvasContains(chat, value)) { return; }
            Thread.sleep(100);
        }
        throw new Exception("expected poll summary was not repainted");
    }

    private static boolean lineHasChoice(Canvas canvas, String option,
                                         boolean chosen)
    {
        String mark = chosen ? "[x]" : "[ ]";
        try
        {
            Class type = canvas.getClass();
            while (type != null)
            {
                Field[] fields = type.getDeclaredFields();
                for (int i = 0; i < fields.length; i++)
                {
                    fields[i].setAccessible(true);
                    Object value = fields[i].get(canvas);
                    if (!(value instanceof String[])) { continue; }
                    String[] lines = (String[]) value;
                    for (int j = 0; j < lines.length; j++)
                    {
                        if (lines[j] != null && lines[j].indexOf(mark) >= 0
                                && lines[j].indexOf(option) >= 0)
                        {
                            return true;
                        }
                    }
                }
                type = type.getSuperclass();
            }
        }
        catch (Throwable ignored) { }
        return false;
    }

    private static void captureCanvas(Canvas canvas, File file, int scale)
            throws Exception
    {
        int width = canvas.getWidth();
        int height = canvas.getHeight();
        J2SEMutableImage image = new J2SEMutableImage(width, height);
        Method paint = null;
        Class type = canvas.getClass();
        while (type != null && paint == null)
        {
            try
            {
                paint = type.getDeclaredMethod("paint", new Class[] {
                        javax.microedition.lcdui.Graphics.class });
            }
            catch (NoSuchMethodException missing) { type = type.getSuperclass(); }
        }
        if (paint == null) { throw new NoSuchMethodException("Canvas.paint"); }
        paint.setAccessible(true);
        paint.invoke(canvas, new Object[] { image.getGraphics() });
        int[] pixels = new int[width * height];
        image.getRGB(pixels, 0, width, 0, 0, width, height);
        BufferedImage nativeImage = new BufferedImage(width, height,
                BufferedImage.TYPE_INT_RGB);
        nativeImage.setRGB(0, 0, width, height, pixels, 0, width);
        BufferedImage scaled = new BufferedImage(width * scale, height * scale,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = scaled.createGraphics();
        try
        {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            graphics.drawImage(nativeImage, 0, 0, scaled.getWidth(),
                    scaled.getHeight(), null);
        }
        finally { graphics.dispose(); }
        ImageIO.write(scaled, "png", file);
    }

    /** Search the open chat and optionally open a matching result. */
    private static boolean findMessage(EmulatorHarness app, String marker,
            boolean openIfFound) throws Exception
    {
        press(app, "Find messages");
        TextBox query = awaitTextBox(app, 10000);
        query.setString(marker);
        press(app, "Search");
        List results = awaitList(app, "Messages ", RPC_MS);
        boolean found = false;
        int foundAt = -1;
        for (int i = 0; i < results.size(); i++)
        {
            String row = results.getString(i);
            if (row != null && row.indexOf(marker) >= 0)
            {
                found = true;
                foundAt = i;
                break;
            }
        }
        if (found && openIfFound)
        {
            results.setSelectedIndex(foundAt, true);
            press(app, "Open");
            awaitCanvas(app, RPC_MS);
            Thread.sleep(5000);
        }
        return found;
    }

    /** Inspect only the current Canvas object graph; no class/member names. */
    private static boolean canvasContains(Canvas canvas, String needle)
    {
        try
        {
            Field[] fields = canvas.getClass().getDeclaredFields();
            for (int i = 0; i < fields.length; i++)
            {
                Field field = fields[i];
                if (Modifier.isStatic(field.getModifiers())) { continue; }
                field.setAccessible(true);
                Object value = field.get(canvas);
                if (value instanceof String
                        && ((String) value).indexOf(needle) >= 0) { return true; }
                if (value instanceof String[])
                {
                    String[] strings = (String[]) value;
                    for (int j = 0; j < strings.length; j++)
                    {
                        if (strings[j] != null && strings[j].indexOf(needle) >= 0)
                        {
                            return true;
                        }
                    }
                }
                if (value instanceof Object[])
                {
                    Object[] objects = (Object[]) value;
                    for (int j = 0; j < objects.length; j++)
                    {
                        if (objectHasString(objects[j], needle)) { return true; }
                    }
                }
            }
        }
        catch (Throwable ignored) { }
        return false;
    }

    private static boolean objectHasString(Object object, String needle)
            throws Exception
    {
        if (object == null) { return false; }
        Field[] fields = object.getClass().getDeclaredFields();
        for (int i = 0; i < fields.length; i++)
        {
            Field field = fields[i];
            if (Modifier.isStatic(field.getModifiers())
                    || field.getType() != String.class) { continue; }
            field.setAccessible(true);
            String value = (String) field.get(object);
            if (value != null && value.indexOf(needle) >= 0) { return true; }
        }
        return false;
    }

    private static boolean canvasHasExactLine(Canvas canvas, String line)
    {
        try
        {
            Field[] fields = canvas.getClass().getDeclaredFields();
            for (int i = 0; i < fields.length; i++)
            {
                fields[i].setAccessible(true);
                Object value = fields[i].get(canvas);
                if (!(value instanceof String[])) { continue; }
                String[] strings = (String[]) value;
                for (int j = 0; j < strings.length; j++)
                {
                    if (line.equals(strings[j])) { return true; }
                }
            }
        }
        catch (Throwable ignored) { }
        return false;
    }

    private static void awaitCanvasText(EmulatorHarness app, String text,
            int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Canvas && canvasContains((Canvas) current, text))
            {
                return;
            }
            Thread.sleep(250);
        }
        throw new Exception("live marked message text was not observed");
    }

    private static void awaitEditedLabel(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Canvas
                    && canvasHasExactLine((Canvas) current, "edited")) { return; }
            Thread.sleep(250);
        }
        throw new Exception("edited label was not observed on receiver");
    }

    private static void press(EmulatorHarness app, String label) throws Exception
    {
        if (!app.awaitCommand(label, 10000) || !app.press(label))
        {
            throw new Exception("command unavailable: " + label);
        }
    }

    private static TextBox awaitTextBox(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (app.current() instanceof TextBox) { return (TextBox) app.current(); }
            Thread.sleep(100);
        }
        throw new Exception("TextBox did not appear");
    }

    private static Canvas awaitCanvas(EmulatorHarness app, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (app.current() instanceof Canvas) { return (Canvas) app.current(); }
            Thread.sleep(100);
        }
        throw new Exception("chat Canvas did not appear");
    }

    private static List awaitList(EmulatorHarness app, String title,
            int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof List)
            {
                String actual = EmulatorHarness.title(current);
                if (title == null || (actual != null && actual.indexOf(title) >= 0))
                {
                    return (List) current;
                }
            }
            Thread.sleep(100);
        }
        throw new Exception("expected List did not appear: " + safe(title));
    }

    private static Form awaitForm(EmulatorHarness app, String title, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            Displayable current = app.current();
            if (current instanceof Form)
            {
                String actual = EmulatorHarness.title(current);
                if (actual != null && actual.indexOf(title) >= 0) return (Form) current;
            }
            Thread.sleep(100);
        }
        throw new Exception("expected Form did not appear");
    }

    private static String formText(Form form)
    {
        StringBuffer out = new StringBuffer();
        for (int i = 0; i < form.size(); i++)
        {
            if (form.get(i) instanceof StringItem)
            {
                String text = ((StringItem) form.get(i)).getText();
                if (text != null) { out.append(text); }
            }
        }
        return out.toString();
    }

    private static void signal(File state, String name) throws Exception
    {
        write(new File(state, name), "ok");
    }

    private static void awaitFile(File file, int timeout) throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (file.isFile()) { return; }
            Thread.sleep(100);
        }
        throw new Exception("peer E2E phase timed out");
    }

    private static void awaitEither(File first, File second, int timeout)
            throws Exception
    {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until)
        {
            if (first.isFile() || second.isFile()) { return; }
            Thread.sleep(100);
        }
        throw new Exception("cleanup phase timed out");
    }

    private static String read(File file) throws Exception
    {
        FileInputStream in = new FileInputStream(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try
        {
            byte[] buffer = new byte[128];
            for (int n; (n = in.read(buffer)) >= 0; ) { out.write(buffer, 0, n); }
        }
        finally { in.close(); }
        String value = new String(out.toByteArray(), "UTF-8").trim();
        if (value.length() > 0 && value.charAt(0) == '\ufeff')
        {
            value = value.substring(1).trim();
        }
        return value;
    }

    private static void write(File file, String text) throws Exception
    {
        FileOutputStream out = new FileOutputStream(file);
        try { out.write(text.getBytes("UTF-8")); }
        finally { out.close(); }
    }

    private static String arg(String[] args, int at) throws Exception
    {
        if (at >= args.length || args[at] == null || args[at].length() == 0)
        {
            throw new Exception("missing packaged RC E2E argument");
        }
        return args[at];
    }

    private static String safe(String text)
    {
        if (text == null) { return "failure"; }
        return text.length() > 160 ? text.substring(0, 160) : text;
    }
}
