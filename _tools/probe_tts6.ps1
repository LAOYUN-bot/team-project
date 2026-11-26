$ErrorActionPreference = "Stop"
[Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime] | Out-Null
[Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType = WindowsRuntime] | Out-Null
$synth = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer
$voices = $synth.AllVoices
foreach ($v in $voices) { Write-Output ("voice: " + $v.DisplayName + " lang=" + $v.Language) }
$zh = $voices | Where-Object { $_.Language -like "zh*" } | Select-Object -First 1
if ($zh) { $synth.Voice = $zh }
$op = $synth.SynthesizeTextToStreamAsync("测试中文语音，第二句。")
$task = [System.WindowsRuntimeSystemExtensions]::AsTask($op)
$task.Wait()
$stream = $task.Result
Write-Output ("stream size=" + $stream.Size)
$reader = New-Object Windows.Storage.Streams.DataReader($stream.GetInputStreamAt(0))
$loadOp = $reader.LoadAsync([uint32]$stream.Size)
$loadTask = [System.WindowsRuntimeSystemExtensions]::AsTask($loadOp)
$loadTask.Wait()
$bytes = New-Object byte[] $stream.Size
$reader.ReadBytes($bytes)
$out = "C:\Users\Lenovo\Desktop\团队项目实训\docs\assets\video\audio\probe6.wav"
[System.IO.File]::WriteAllBytes($out, $bytes)
Write-Output ("wrote bytes=" + (Get-Item -LiteralPath $out).Length)
