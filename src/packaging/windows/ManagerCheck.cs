using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using Microsoft.Deployment.WindowsInstaller;

public static class ManagerCheck
{
    [CustomAction]
    public static ActionResult PrepareManager(Session session)
    {
        string path = Path.Combine(session.GetTargetPath("INSTALLDIR"), "NetProxy.exe");
        bool interactive = session["UILevel"] == "5";
        bool close = interactive && session["CloseManagerOnUpdate"] == "1";
        while (!Ready(path, close))
        {
            session.Log("NetProxy manager is still running in the target directory.");
            if (!interactive) return ActionResult.Failure;
            using (var message = new Record(0))
            {
                message.FormatString = "NetProxy 管理器仍在运行。请保存编辑并退出管理器，然后重试。";
                var prompt = InstallMessage.User | (InstallMessage)MessageButtons.RetryCancel | (InstallMessage)MessageIcon.Warning;
                if (session.Message(prompt, message) != MessageResult.Retry) return ActionResult.UserExit;
            }
            close = false;
        }
        return ActionResult.Success;
    }

    internal static bool Ready(string path, bool close)
    {
        var processes = Process.GetProcessesByName("NetProxy");
        var matched = new List<Process>();
        try
        {
            foreach (var process in processes)
            {
                try
                {
                    var module = process.MainModule;
                    if (module == null || !path.Equals(module.FileName, StringComparison.OrdinalIgnoreCase)) continue;
                    matched.Add(process);
                    if (close) process.CloseMainWindow();
                }
                catch (InvalidOperationException) { /* 枚举后进程已经退出。 */ }
                catch (Win32Exception) { /* 不向无法确认路径的进程发送消息。 */ }
            }
            // jpackage 启动器和窗口进程同名，先通知窗口，再等待二者释放运行库。
            return matched.TrueForAll(p => p.WaitForExit(close ? 5000 : 0));
        }
        finally
        {
            foreach (var process in processes) process.Dispose();
        }
    }
}
