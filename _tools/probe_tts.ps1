$ErrorActionPreference = "Stop"
$v = New-Object -ComObject SAPI.SpVoice
$t = $v.GetVoices()
for ($i = 0; $i -lt $t.Count; $i++) { Write-Output ("{0} : {1}" -f $i, $t.Item($i).GetDescription()) }
$out = "C:\Users\Lenovo\Desktop\probe_tts.wav"
$s = New-Object -ComObject SAPI.SpFileStream
try {
  $s.Open($out, 3, $false)
  Write-Output "open ok"
  $v.AudioOutputStream = $s
  $v.Speak("测试中文语音") | Out-Null
  $s.Close()
  Write-Output ("speak ok bytes=" + (Get-Item $out).Length)
} catch {
  Write-Output ("ERR: " + $_.Exception.Message + " HR=0x" + ('{0:X}' -f $_.Exception.HResult))
}
