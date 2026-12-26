using Quartz.Windows.UI;

namespace Quartz.Windows;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        using var mutex = new Mutex(true, "Quartz_Windows_SingleInstance", out bool createdNew);
        if (!createdNew)
        {
            MessageBox.Show("Quartz уже запущен (проверьте системный трей).", "Quartz", MessageBoxButtons.OK, MessageBoxIcon.Information);
            return;
        }

        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        ApplicationConfiguration.Initialize();
        Application.Run(new MainForm());
    }
}
