$ErrorActionPreference = "Stop"
$v = New-Object -ComObject SAPI.SpVoice
$v.Voice = $v.GetVoices().Item(0)
$out = "C:\Users\Lenovo\Desktop\probe_tts.wav"
if (Test-Path $out) { Remove-Item $out -Force }
$s = New-Object -ComObject SAPI.SpFileStream
$attempts = @(
  @{ name = "3args typed"; run = { $s.Open($out, [int]3, [bool]$false) } },
  @{ name = "2args"; run = { $s.Open($out, 3) } },
  @{ name = "3args Create"; run = { $s.Open($out, [int]3, [bool]$true) } }
)
foreach ($a in $attempts) {
  try {
    & $a.run
    Write-Output ("OK " + $a.name + " fmt=" + $s.Format.Type)
    $v.AudioOutputStream = $s
    $v.Speak("测试中文语音") | Out-Null
    $s.Close()
    Write-Output ("bytes=" + (Get-Item $out).Length)
    break
  } catch {
    Write-Output ("FAIL " + $a.name + " : " + $_.Exception.Message)
    try { $s.Close() } catch {}
  }
}
