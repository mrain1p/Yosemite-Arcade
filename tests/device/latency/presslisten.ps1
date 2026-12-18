# presslisten.ps1: temporary latency-test helper (delete after the test).
# Waits for UDP messages "D" or "U" on port 47777 and presses Down or Up for 100 ms (keyboard, to the window in front).
Add-Type @"
using System; using System.Runtime.InteropServices;
public static class Kb {
  [StructLayout(LayoutKind.Sequential)] struct KEYBDINPUT { public ushort wVk; public ushort wScan; public uint dwFlags; public uint time; public IntPtr dwExtraInfo; }
  [StructLayout(LayoutKind.Explicit, Size=40)] struct INPUT { [FieldOffset(0)] public uint type; [FieldOffset(8)] public KEYBDINPUT ki; }
  [DllImport("user32.dll")] static extern uint SendInput(uint n, INPUT[] i, int size);
  public static void Key(ushort vk, ushort scan, bool up, bool ext) {
    var i = new INPUT[1]; i[0].type = 1; i[0].ki.wVk = vk; i[0].ki.wScan = scan;
    i[0].ki.dwFlags = (ext ? 0x0001u : 0u) | (up ? 0x0002u : 0u); // extended key (arrows), key up
    SendInput(1, i, Marshal.SizeOf(typeof(INPUT)));
  }
}
"@
$udp = New-Object System.Net.Sockets.UdpClient 47777
$ep = New-Object System.Net.IPEndPoint ([System.Net.IPAddress]::Any, 0)
while ($true) {
  $b = $udp.Receive([ref]$ep)
  $m = [Text.Encoding]::ASCII.GetString($b).Trim()
  if ($m -eq 'Q') { break }
  $ext = $true
  if ($m -eq 'D') { $vk = 0x28; $sc = 0x50 } elseif ($m -eq 'U') { $vk = 0x26; $sc = 0x48 } elseif ($m -eq 'S') { $vk = 0x0D; $sc = 0x1C; $ext = $false } else { continue }
  [Kb]::Key($vk, $sc, $false, $ext); Start-Sleep -Milliseconds 100; [Kb]::Key($vk, $sc, $true, $ext)
}
