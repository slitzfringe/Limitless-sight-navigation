# Scores the model's saved masks (premask) against hand labels without a phone.
# The premasks were exported from the real model on the device, so the numbers match Score-Labels.ps1.
# Usage: .\tools\Score-Offline.ps1 [-Folder recordings\labeling]
param([string]$Folder = (Join-Path $PSScriptRoot '..\recordings\labeling'))

Add-Type -AssemblyName System.Drawing
Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @'
using System; using System.Drawing; using System.Drawing.Imaging;
public static class MaskScorer {
  public static byte[] Gray(string path, out int w, out int h) {
    using (var bmp = new Bitmap(path)) {
      w = bmp.Width; h = bmp.Height; var result = new byte[w * h];
      var data = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
      var buffer = new byte[Math.Abs(data.Stride) * h];
      System.Runtime.InteropServices.Marshal.Copy(data.Scan0, buffer, 0, buffer.Length);
      for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) result[y * w + x] = buffer[y * data.Stride + x * 4 + 1];
      bmp.UnlockBits(data);
      return result;
    }
  }
  // Returns true positives, false positives (model road, label not road), false negatives (missed road).
  public static long[] Count(byte[] label, int lw, int lh, byte[] model) {
    long tp = 0, fp = 0, fn = 0;
    for (int y = 0; y < 128; y++) for (int x = 0; x < 256; x++) {
      bool truth = label[(y * lh / 128) * lw + (x * lw / 256)] > 127, predicted = model[y * 256 + x] > 127;
      if (truth && predicted) tp++; else if (predicted) fp++; else if (truth) fn++;
    }
    return new long[] { tp, fp, fn };
  }
}
'@

$rows = @()
foreach ($label in Get-ChildItem (Join-Path $Folder 'labels') -Filter *.png | Sort-Object Name) {
    $lw = 0; $lh = 0; $mw = 0; $mh = 0
    $truth = [MaskScorer]::Gray($label.FullName, [ref]$lw, [ref]$lh)
    $model = [MaskScorer]::Gray((Join-Path $Folder "premask\$($label.BaseName).png"), [ref]$mw, [ref]$mh)
    $c = [MaskScorer]::Count($truth, $lw, $lh, $model)
    $union = $c[0] + $c[1] + $c[2]
    $rows += [pscustomobject]@{ frame = $label.BaseName; tp = $c[0]; fp = $c[1]; fn = $c[2]; iou = [math]::Round($(if ($union) { $c[0] / $union } else { 1 }), 3) }
}
if (-not $rows) { throw 'No labels found.' }
$sum = { param($f) ($rows | Measure-Object $f -Sum).Sum }
$tp = & $sum 'tp'; $fp = & $sum 'fp'; $fn = & $sum 'fn'
$rows | Export-Csv (Join-Path $Folder 'scores_offline.csv') -NoTypeInformation
Write-Host ("frames={0} mean_iou={1:N3} pooled_iou={2:N3} precision={3:N3} recall={4:N3} leakage_of_predicted={5:N3}" -f `
    $rows.Count, ($rows | Measure-Object iou -Average).Average, ($tp / ($tp + $fp + $fn)), ($tp / ($tp + $fp)), ($tp / ($tp + $fn)), ($fp / ($tp + $fp)))
Write-Host ("frames with IoU < 0.7: {0}" -f @($rows | Where-Object { $_.iou -lt 0.7 }).Count)
Write-Host 'Most false road (model painted road, label says not road):'
$rows | Sort-Object fp -Descending | Select-Object -First 5 frame, fp, iou | Format-Table -AutoSize
Write-Host 'Most missed road:'
$rows | Sort-Object fn -Descending | Select-Object -First 5 frame, fn, iou | Format-Table -AutoSize
