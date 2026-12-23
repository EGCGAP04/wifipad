# Checks on Windows that a game would see the gamepad: sends packets like the phone and reads the pad with XInput.
# VIIPER has to be running, the server installed with "gradlew :server:installDist", and not running: this starts it.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$script:fails = 0

Add-Type -TypeDefinition @'
using System; using System.Diagnostics; using System.IO; using System.Net.Sockets; using System.Runtime.InteropServices; using System.Threading;
public static class Pad {
  [StructLayout(LayoutKind.Sequential)] struct State { public uint packet; public ushort buttons; public byte lt, rt; public short lx, ly, rx, ry; }
  // Entry 100 is XInputGetState plus the Guide button.
  [DllImport("xinput1_4.dll", EntryPoint = "#100")] static extern uint GetState(uint index, out State state);
  static readonly UdpClient udp = new UdpClient(); static uint seq;
  public static string Read(uint i) {
    State s; uint error = GetState(i, out s);
    return error != 0 ? "none (" + error + ")" : string.Format("{0:x4} {1} {2} {3} {4} {5} {6}", s.buttons, s.lt, s.rt, s.lx, s.ly, s.rx, s.ry);
  }
  public static void Send(int buttons, int lx, int ly, int rx, int ry, int lt, int rt, int millis) {
    var time = Stopwatch.StartNew();
    while (time.ElapsedMilliseconds < millis) {
      var bytes = new MemoryStream(); var w = new BinaryWriter(bytes);
      w.Write((byte)'G'); w.Write((byte)'P'); w.Write((byte)1); w.Write((byte)0); w.Write(++seq); w.Write((ushort)buttons);
      w.Write((short)lx); w.Write((short)ly); w.Write((short)rx); w.Write((short)ry); w.Write((byte)lt); w.Write((byte)rt);
      udp.Send(bytes.ToArray(), 20, "127.0.0.1", 7654); Thread.Sleep(16);
    }
  }
}
'@

function Check($name, $ok, $info) {
    if (-not $ok) { $script:fails++ }
    Write-Host "$(if ($ok) { 'OK  ' } else { 'FAIL' }) $name  [$info]"
}
function FindPad { 0..3 | Where-Object { [Pad]::Read($_) -notlike 'none*' } | Select-Object -First 1 }
function WaitFor($condition, $seconds) {
    $time = [Diagnostics.Stopwatch]::StartNew()
    while (-not (& $condition) -and $time.Elapsed.TotalSeconds -lt $seconds) { Start-Sleep -Milliseconds 100 }
    [int]$time.ElapsedMilliseconds
}

Check 'no pad at the start' ($null -eq (FindPad)) (0..3 | ForEach-Object { [Pad]::Read($_) })
$log = Join-Path ([IO.Path]::GetTempPath()) 'wifipad-server.log'
$server = Start-Process "$root\server\build\install\server\bin\server.bat" -PassThru -NoNewWindow -RedirectStandardOutput $log -RedirectStandardError "$log.err"
$ms = WaitFor { $null -ne (FindPad) } 30
$pad = FindPad
Get-Content $log, "$log.err" | ForEach-Object { Write-Host "     server: $_" }
Get-PnpDevice -PresentOnly | Where-Object InstanceId -like '*VID_045E&PID_028E*' | ForEach-Object {
    $problem = ($_ | Get-PnpDeviceProperty -KeyName DEVPKEY_Device_ProblemCode).Data
    Write-Host "     device: $($_.Status) $problem $($_.Class) $($_.FriendlyName) $($_.InstanceId)"
}
Check 'XInput sees the pad' ($null -ne $pad) "slot $pad, $ms ms"

if ($null -ne $pad) {
    $names = 'A B X Y LB RB Back Start Guide L3 R3 Up Down Left Right' -split ' '
    $bits = 0x1000, 0x2000, 0x4000, 0x8000, 0x100, 0x200, 0x20, 0x10, 0x400, 0x40, 0x80, 1, 2, 4, 8
    # The very first state, held: is it late or lost? Only changes are sent to VIIPER.
    foreach ($try in 1..3) {
        $time = [Diagnostics.Stopwatch]::StartNew(); $seen = $null
        while ($null -eq $seen -and $time.ElapsedMilliseconds -lt 3000) {
            [Pad]::Send(1, 0, 0, 0, 0, 0, 0, 20)
            if ([Pad]::Read($pad) -like '1000*') { $seen = $time.ElapsedMilliseconds }
        }
        Check "A held, try $try" ($null -ne $seen) "$seen ms"
        [Pad]::Send(0, 0, 0, 0, 0, 0, 0, 200)
        Check "A released, try $try" ([Pad]::Read($pad) -like '0000*') ([Pad]::Read($pad))
    }
    Get-Content $log | Select-Object -Skip 1 | ForEach-Object { Write-Host "     server: $_" }
    for ($i = 0; $i -lt 15; $i++) {
        [Pad]::Send((1 -shl $i), 0, 0, 0, 0, 0, 0, 120)
        $read = [Pad]::Read($pad)
        Check $names[$i] ($read -eq ('{0:x4} 0 0 0 0 0 0' -f $bits[$i])) $read
    }
    [Pad]::Send(0, 32767, -32768, -32767, 32767, 255, 128, 120)
    $read = [Pad]::Read($pad)
    Check 'sticks and triggers, up is positive' ($read -eq '0000 255 128 32767 32767 -32767 -32767') $read
    [Pad]::Send(1, 1000, 0, 0, 0, 0, 0, 120)
    $ms = WaitFor { [Pad]::Read($pad) -eq '0000 0 0 0 0 0 0' } 3
    Check 'releases everything when the phone goes silent' ($ms -lt 600) "$ms ms"
}
taskkill /PID $server.Id /T /F | Out-Null
$ms = WaitFor { $null -eq (FindPad) } 15
Check 'the pad goes away if the server dies' ($null -eq (FindPad)) "$ms ms"
Write-Host "$script:fails failures"
exit [int]($script:fails -gt 0)
