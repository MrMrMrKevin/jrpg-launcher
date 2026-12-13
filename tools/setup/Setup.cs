// JRPG Launcher setup: one .exe that connects to the TV, installs the launcher (APK embedded) and debloats.
// Built by scripts/build-setup.ps1 with the C# compiler that ships with Windows (C# 5, .NET Framework 4).
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Net;
using System.Reflection;
using System.Text;

static class Setup
{
    const string Pkg = "dev.kevin.jrpglauncher";
    const string AdbZip = "https://dl.google.com/android/repository/platform-tools-latest-windows.zip";
    static string adb;      // path to adb.exe
    static string serial;   // chosen TV

    // Same list as scripts/debloat.ps1. Only installed packages are touched; nothing is deleted.
    static readonly string[][] Bloat = {
        new[] { "com.sony.dtv.promos", "Sony promotions and bonus-offer notifications" },
        new[] { "com.sony.dtv.livingfit", "Sony BRAVIA CAM fitness app" },
        new[] { "com.sony.dtv.sonyselect", "Sony Select app recommendations" },
        new[] { "com.sony.dtv.bravialifehack", "Sony 'Lifehack' tips" },
        new[] { "com.sony.dtv.demomode", "Store demo mode" },
        new[] { "com.sony.dtv.retailmode", "Store retail mode" },
        new[] { "com.google.android.videos", "Google TV / Play Movies store" },
        new[] { "com.google.android.youtube.tvmusic", "YouTube Music" },
        new[] { "com.google.android.play.games", "Google Play Games" },
        new[] { "com.google.android.apps.tv.dreamx", "Google ambient screensaver (the launcher has its own)" },
        new[] { "com.google.android.tvrecommendations", "Home-screen recommendation feeds" },
        new[] { "com.google.android.leanbacklauncher.recommendations", "Old home-screen recommendation feeds" },
        new[] { "com.google.android.feedback", "Google feedback reporter" },
    };
    static readonly string[] StockHome = {
        "com.google.android.apps.tv.launcherx", "com.google.android.tungsten.setupwraith", "com.sony.dtv.launcherxcustomizer"
    };

    static int Main()
    {
        Console.OutputEncoding = Encoding.UTF8;
        Console.Title = "JRPG Launcher Setup";
        try
        {
            Banner();
            if (!FindAdb()) return Fail("adb is needed to talk to the TV.");
            if (!Connect()) return Fail("Couldn't connect to the TV.");
            while (true)
            {
                Console.WriteLine();
                Title("What do you want to do?");
                Console.WriteLine("  1  Install the JRPG Launcher and make it the home screen");
                Console.WriteLine("  2  Debloat (turn off preinstalled extras)");
                Console.WriteLine("  3  Both (recommended)");
                Console.WriteLine("  4  Put the normal Google TV home screen back");
                Console.WriteLine("  5  Undo debloat");
                Console.WriteLine("  6  Exit");
                string c = Ask("Choose 1-6", "3");
                if (c == "1") Install();
                else if (c == "2") Debloat(false);
                else if (c == "3") { if (Install()) Debloat(false); }
                else if (c == "4") Restore();
                else if (c == "5") Debloat(true);
                else break;
            }
            return 0;
        }
        catch (Exception e) { return Fail(e.Message); }
        finally { Console.WriteLine(); Console.Write("Press Enter to close."); Console.ReadLine(); }
    }

    // ---------------- UI helpers ----------------
    static void Banner()
    {
        Color(ConsoleColor.Yellow, "\n  ===============================\n      J R P G   L A U N C H E R\n           S E T U P\n  ===============================\n");
        Console.WriteLine("  Your TV and this PC must be on the same network.\n");
    }
    static void Title(string s) { Color(ConsoleColor.Cyan, "== " + s + " =="); }
    static void Color(ConsoleColor c, string s) { var o = Console.ForegroundColor; Console.ForegroundColor = c; Console.WriteLine(s); Console.ForegroundColor = o; }
    static void Ok(string s) { Color(ConsoleColor.Green, "  OK  " + s); }
    static void Warn(string s) { Color(ConsoleColor.Yellow, "  !   " + s); }
    static int Fail(string s) { Color(ConsoleColor.Red, "\n  ERROR: " + s); return 1; }
    static string Ask(string q, string def)
    {
        Console.Write("  " + q + (def != null ? " [" + def + "]" : "") + ": ");
        string a = (Console.ReadLine() ?? "").Trim();
        return a.Length == 0 && def != null ? def : a;
    }
    static bool Yes(string q) { return Yes(q, true); }
    static bool Yes(string q, bool def) { return Ask(q + " (y/n)", def ? "y" : "n").ToLower().StartsWith("y"); }

    // ---------------- adb ----------------
    static string Run(string args, out int code)
    {
        var p = new ProcessStartInfo(adb, args)
        {
            UseShellExecute = false, RedirectStandardOutput = true, RedirectStandardError = true, CreateNoWindow = true,
            StandardOutputEncoding = Encoding.UTF8
        };
        using (var proc = Process.Start(p))
        {
            string o = proc.StandardOutput.ReadToEnd() + proc.StandardError.ReadToEnd();
            proc.WaitForExit();
            code = proc.ExitCode;
            return o.Trim();
        }
    }
    static string Run(string args) { int c; return Run(args, out c); }
    static string Shell(string cmd, out int code) { return Run("-s \"" + serial + "\" shell " + cmd, out code); }
    static string Shell(string cmd) { int c; return Shell(cmd, out c); }

    static bool FindAdb()
    {
        Title("Step 1: adb (Android's connection tool)");
        string here = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "platform-tools", "adb.exe");
        string cache = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "JrpgLauncherSetup", "platform-tools", "adb.exe");
        foreach (string c in new[] { here, cache }) if (File.Exists(c)) { adb = c; Ok("Using " + c); return true; }
        foreach (string dir in (Environment.GetEnvironmentVariable("PATH") ?? "").Split(';'))
        {
            try
            {
                string c = Path.Combine(dir.Trim(), "adb.exe");
                if (dir.Trim().Length > 0 && File.Exists(c)) { adb = c; Ok("Using " + c); return true; }
            }
            catch (ArgumentException) { }
        }
        Warn("adb isn't installed.");
        if (!Yes("Download Google's official platform-tools (about 7 MB)?")) return false;
        string root = Path.GetDirectoryName(Path.GetDirectoryName(cache));
        Directory.CreateDirectory(root);
        string zip = Path.Combine(root, "platform-tools.zip");
        ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072;   // TLS 1.2
        using (var wc = new WebClient()) wc.DownloadFile(AdbZip, zip);
        if (Directory.Exists(Path.Combine(root, "platform-tools"))) Directory.Delete(Path.Combine(root, "platform-tools"), true);
        ZipFile.ExtractToDirectory(zip, root);
        File.Delete(zip);
        adb = cache;
        Ok("Downloaded to " + Path.GetDirectoryName(cache));
        return File.Exists(adb);
    }

    static List<string> Devices()
    {
        var list = new List<string>();
        foreach (string line in Run("devices").Split('\n').Skip(1))
        {
            // "<serial>\tdevice". Wireless serials can contain spaces, so split on the tab only.
            string[] parts = line.TrimEnd().Split('\t');
            if (parts.Length >= 2 && parts[parts.Length - 1].Trim() == "device") list.Add(parts[0].Trim());
        }
        return list;
    }

    static bool Connect()
    {
        Title("Step 2: connect to the TV");
        Run("start-server");
        for (int attempt = 0; attempt < 5; attempt++)
        {
            var devs = Devices();
            if (devs.Count == 0 && Run("devices").Contains("offline"))
            {
                Warn("The TV is listed but offline (asleep, or wireless debugging restarted). Trying to reconnect...");
                Run("reconnect offline");
                System.Threading.Thread.Sleep(3000);
                devs = Devices();
                if (devs.Count == 0)
                    Console.WriteLine("  Make sure the TV is on (not in standby). If wireless debugging shows a new port, enter it below.");
            }
            if (devs.Count == 1) { serial = devs[0]; Ok("Connected: " + Model()); return true; }
            if (devs.Count > 1)
            {
                for (int i = 0; i < devs.Count; i++) Console.WriteLine("  " + (i + 1) + "  " + devs[i]);
                int n;
                if (int.TryParse(Ask("Which one is the TV?", "1"), out n) && n >= 1 && n <= devs.Count)
                { serial = devs[n - 1]; Ok("Using " + Model()); return true; }
                continue;
            }
            Console.WriteLine(@"
  On the TV:
   1. Settings > System > About > press OK 7 times on 'Android TV OS build'
   2. Settings > System > Developer options > turn on 'USB debugging' and 'Wireless debugging'
   3. Open 'Wireless debugging'. It shows an IP address & port, e.g. 192.168.0.50:41111
");
            if (Yes("Has this PC been paired with the TV before?") == false)
            {
                Console.WriteLine("  On the TV open 'Pair device with pairing code'. It shows a code and an IP & port.");
                string pairAddr = Ask("IP & port from the PAIRING screen", null);
                string code = Ask("Pairing code", null);
                Console.WriteLine("  " + Run("pair " + pairAddr + " " + code));
            }
            string addr = Ask("IP & port from the main Wireless debugging screen", null);
            Console.WriteLine("  " + Run("connect " + addr));
            Console.WriteLine("  If the TV asks 'Allow debugging?', choose Always allow > OK.");
            System.Threading.Thread.Sleep(2500);
        }
        return false;
    }

    static string Model()
    {
        int code;
        string m = Shell("getprop ro.product.model", out code);
        return (code == 0 && m.Length > 0 ? m : "TV") + " (" + serial + ")";
    }

    // ---------------- Install ----------------
    static bool Install()
    {
        Title("Installing the JRPG Launcher");
        string apk = Path.Combine(Path.GetTempPath(), "jrpg-launcher.apk");
        using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream("app-release.apk"))
        {
            if (s == null) { Fail("This setup was built without the app inside."); return false; }
            using (var f = File.Create(apk)) s.CopyTo(f);
        }
        int code;
        string o = Run("-s \"" + serial + "\" install -r \"" + apk + "\"", out code);
        File.Delete(apk);
        if (code != 0 || !o.Contains("Success")) { Fail("Install failed: " + o); return false; }
        Ok("Installed");
        Shell("cmd notification allow_listener " + Pkg + "/" + Pkg + ".MediaListener");
        Ok("Now playing / last played allowed");
        Shell("appops set " + Pkg + " GET_USAGE_STATS allow");
        Ok("Play history allowed");
        Shell("pm grant " + Pkg + " android.permission.READ_MEDIA_IMAGES");
        Shell("pm grant " + Pkg + " android.permission.READ_EXTERNAL_STORAGE");
        Ok("Photo screensaver allowed");
        Shell("settings put secure screensaver_components " + Pkg + "/" + Pkg + ".StarDream");
        Ok("Screensaver set");
        Shell("cmd package set-home-activity " + Pkg + "/.MainActivity");
        foreach (string p in StockHome) Shell("pm disable-user --user 0 " + p);
        Ok("Home screen set");
        Color(ConsoleColor.Green, "\n  Done! Press Home on the remote. If the TV asks, pick 'JRPG Launcher' and 'Always'.");
        return true;
    }

    static void Restore()
    {
        Title("Putting the normal home screen back");
        foreach (string p in StockHome) Shell("pm enable " + p);
        Shell("settings delete secure screensaver_components");
        Ok("Stock home restored. Press Home on the remote.");
        if (Yes("Also uninstall the JRPG Launcher?")) Ok(Run("-s \"" + serial + "\" uninstall " + Pkg));
    }

    // ---------------- Debloat ----------------
    static void Debloat(bool undo)
    {
        Title(undo ? "Undo debloat" : "Debloat");
        int code;
        string list = Shell("pm list packages", out code);
        if (code != 0 || !list.Contains("package:")) { Fail("Couldn't read the TV's app list: " + list); return; }
        var installed = new HashSet<string>(list.Split('\n')
            .Select(l => l.Trim().Replace("package:", "")).Where(l => l.Length > 0));
        var targets = Bloat.Where(b => installed.Contains(b[0])).ToList();
        bool assistant = !undo && installed.Contains("com.google.android.katniss") &&
            Yes("Also turn off Google Assistant? (the remote's voice button stops working)", false);
        if (assistant || (undo && installed.Contains("com.google.android.katniss")))
            targets.Add(new[] { "com.google.android.katniss", "Google Assistant" });
        if (targets.Count == 0) { Ok("Nothing on the list is installed on this TV."); return; }
        Console.WriteLine("  These will be turned " + (undo ? "back ON" : "OFF") + " (nothing is deleted):");
        foreach (var t in targets) Console.WriteLine("    " + t[0].PadRight(52) + t[1]);
        Console.WriteLine("  Streaming apps are never touched.");
        if (!Yes("Continue?")) { Console.WriteLine("  Nothing changed."); return; }
        foreach (var t in targets)
        {
            string o = Shell(undo ? "pm enable " + t[0] : "pm disable-user --user 0 " + t[0]);
            Console.WriteLine("    " + t[0] + ": " + o);
        }
        Ok(undo ? "Everything on the list is back on." : "Debloated. Run this again and pick 5 to undo.");
    }
}
