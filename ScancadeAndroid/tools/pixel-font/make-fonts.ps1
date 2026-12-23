# Builds the app's two pixel fonts from the bitmaps below (original artwork, no outside font files).
#   scancade_pixel.ttf - 5x7 text font with lower case and common accents
#   scancade_title.ttf - 6x8 heavy capitals for headings
# Usage: powershell -File make-fonts.ps1 [-OutDir path\to\res\font]
param([string]$OutDir = (Join-Path $PSScriptRoot '..\..\app\src\main\res\font'))
$ErrorActionPreference = 'Stop'

# char = rows from top to bottom in hex. Text font: 7 rows, plus 2 optional rows below the baseline.
$textGlyphs = @'
! 04 04 04 04 04 00 04
" 0A 0A 0A 00 00 00 00
# 0A 0A 1F 0A 1F 0A 0A
$ 04 0F 14 0E 05 1E 04
% 18 19 02 04 08 13 03
& 0C 12 14 08 15 12 0D
' 04 04 04 00 00 00 00
( 02 04 08 08 08 04 02
) 08 04 02 02 02 04 08
* 00 04 15 0E 15 04 00
+ 00 04 04 1F 04 04 00
, 00 00 00 00 00 0C 0C 04 08
- 00 00 00 0E 00 00 00
. 00 00 00 00 00 0C 0C
/ 01 01 02 04 08 10 10
0 0E 11 13 15 19 11 0E
1 04 0C 04 04 04 04 0E
2 0E 11 01 02 04 08 1F
3 1F 02 04 02 01 11 0E
4 02 06 0A 12 1F 02 02
5 1F 10 1E 01 01 11 0E
6 06 08 10 1E 11 11 0E
7 1F 01 02 04 08 08 08
8 0E 11 11 0E 11 11 0E
9 0E 11 11 0F 01 02 0C
: 00 0C 0C 00 0C 0C 00
; 00 0C 0C 00 0C 0C 04 08
< 02 04 08 10 08 04 02
= 00 00 1F 00 1F 00 00
> 08 04 02 01 02 04 08
? 0E 11 01 02 04 00 04
@ 0E 11 17 15 17 10 0E
A 0E 11 11 1F 11 11 11
B 1E 11 11 1E 11 11 1E
C 0E 11 10 10 10 11 0E
D 1E 11 11 11 11 11 1E
E 1F 10 10 1E 10 10 1F
F 1F 10 10 1E 10 10 10
G 0E 11 10 17 11 11 0F
H 11 11 11 1F 11 11 11
I 0E 04 04 04 04 04 0E
J 07 02 02 02 02 12 0C
K 11 12 14 18 14 12 11
L 10 10 10 10 10 10 1F
M 11 1B 15 15 11 11 11
N 11 19 19 15 13 13 11
O 0E 11 11 11 11 11 0E
P 1E 11 11 1E 10 10 10
Q 0E 11 11 11 15 12 0D
R 1E 11 11 1E 14 12 11
S 0F 10 10 0E 01 01 1E
T 1F 04 04 04 04 04 04
U 11 11 11 11 11 11 0E
V 11 11 11 11 11 0A 04
W 11 11 11 15 15 1B 11
X 11 11 0A 04 0A 11 11
Y 11 11 0A 04 04 04 04
Z 1F 01 02 04 08 10 1F
[ 0E 08 08 08 08 08 0E
\ 10 10 08 04 02 01 01
] 0E 02 02 02 02 02 0E
^ 04 0A 11 00 00 00 00
_ 00 00 00 00 00 00 1F
` 08 04 02 00 00 00 00
a 00 00 0E 01 0F 11 0F
b 10 10 1E 11 11 11 1E
c 00 00 0E 11 10 11 0E
d 01 01 0F 11 11 11 0F
e 00 00 0E 11 1F 10 0E
f 06 08 1C 08 08 08 08
g 00 00 0F 11 11 11 0F 01 0E
h 10 10 1E 11 11 11 11
i 04 00 04 04 04 04 04
j 04 00 04 04 04 04 04 04 08
k 10 10 12 14 18 14 12
l 08 08 08 08 08 08 04
m 00 00 1A 15 15 15 15
n 00 00 1E 11 11 11 11
o 00 00 0E 11 11 11 0E
p 00 00 1E 11 11 11 1E 10 10
q 00 00 0F 11 11 11 0F 01 01
r 00 00 16 18 10 10 10
s 00 00 0F 10 0E 01 1E
t 08 08 1C 08 08 08 06
u 00 00 11 11 11 11 0F
v 00 00 11 11 11 0A 04
w 00 00 11 15 15 15 0A
x 00 00 11 0A 04 0A 11
y 00 00 11 11 11 11 0F 01 0E
z 00 00 1F 02 04 08 1F
{ 02 04 04 08 04 04 02
| 04 04 04 04 04 04 04
} 08 04 04 02 04 04 08
~ 00 00 08 15 02 00 00
00A3 06 09 08 1C 08 08 1F
00A5 11 0A 1F 04 1F 04 04
00B7 00 00 00 0C 0C 00 00
00C9 02 04 1F 10 1E 10 1F
00D1 0D 12 11 19 15 13 11
00E0 08 04 0E 01 0F 11 0F
00E1 02 04 0E 01 0F 11 0F
00E2 04 0A 0E 01 0F 11 0F
00E4 0A 00 0E 01 0F 11 0F
00E7 00 00 0E 11 10 11 0E 04 08
00E8 08 04 0E 11 1F 10 0E
00E9 02 04 0E 11 1F 10 0E
00EA 04 0A 0E 11 1F 10 0E
00ED 02 04 00 04 04 04 04
00F1 0D 12 00 1E 11 11 11
00F3 02 04 0E 11 11 11 0E
00F6 0A 00 0E 11 11 11 0E
00FA 02 04 11 11 11 11 0F
00FC 0A 00 11 11 11 11 0F
2013 00 00 00 1F 00 00 00
2014 00 00 00 1F 00 00 00
2018 02 04 04 00 00 00 00
2019 04 04 08 00 00 00 00
201C 09 12 12 00 00 00 00
201D 12 12 09 00 00 00 00
2022 00 00 0E 0E 0E 00 00
2026 00 00 00 00 00 00 15
20AC 06 09 1C 08 1C 09 06
20B1 1E 09 1F 0E 08 08 08
'@

# Title font: "char width rows". Lower case letters reuse the capitals.
$titleGlyphs = @'
! 2 3 3 3 3 3 0 3 3
" 5 1B 1B 1B 0 0 0 0 0
& 6 1C 36 36 1C 3D 37 3E 1D
' 2 3 3 2 0 0 0 0 0
( 3 1 3 6 6 6 6 3 1
) 3 4 6 3 3 3 3 6 4
+ 6 0 0C 0C 3F 3F 0C 0C 0
, 2 0 0 0 0 0 3 3 2
- 4 0 0 0 F F 0 0 0
. 2 0 0 0 0 0 0 3 3
/ 5 3 3 6 6 C C 18 18
: 2 0 3 3 0 0 3 3 0
? 6 1E 3F 33 06 0C 00 0C 0C
% 6 33 33 06 0C 0C 18 33 33
0 6 1E 3F 33 37 3B 33 3F 1E
1 4 6 E E 6 6 6 F F
2 6 1E 3F 33 06 0C 18 3F 3F
3 6 3E 3F 03 0E 0E 03 3F 3E
4 6 06 0E 1E 36 3F 3F 06 06
5 6 3F 3F 30 3E 3F 03 3F 3E
6 6 1E 3E 30 3E 3F 33 3F 1E
7 6 3F 3F 03 06 06 0C 0C 0C
8 6 1E 3F 33 1E 1E 33 3F 1E
9 6 1E 3F 33 3F 1F 03 1F 1E
A 6 1E 3F 33 33 3F 3F 33 33
B 6 3E 3F 33 3E 3E 33 3F 3E
C 6 1E 3F 33 30 30 33 3F 1E
D 6 3E 3F 33 33 33 33 3F 3E
E 6 3F 3F 30 3E 3E 30 3F 3F
F 6 3F 3F 30 3E 3E 30 30 30
G 6 1F 3F 30 37 37 33 3F 1F
H 6 33 33 33 3F 3F 33 33 33
I 2 3 3 3 3 3 3 3 3
J 6 03 03 03 03 03 33 3F 1E
K 6 33 37 3E 3C 3C 3E 37 33
L 6 30 30 30 30 30 30 3F 3F
M 8 C3 E7 FF FF DB C3 C3 C3
N 6 33 3B 3B 3F 3F 37 37 33
O 6 1E 3F 33 33 33 33 3F 1E
P 6 3E 3F 33 33 3F 3E 30 30
Q 6 1E 3F 33 33 33 37 3F 1F
R 6 3E 3F 33 33 3E 3E 37 33
S 6 1F 3F 30 3E 1F 03 3F 3E
T 6 3F 3F 0C 0C 0C 0C 0C 0C
U 6 33 33 33 33 33 33 3F 1E
V 6 33 33 33 33 33 3F 1E 0C
W 8 C3 C3 C3 DB FF FF E7 C3
X 6 33 33 3F 1E 1E 3F 33 33
Y 6 33 33 33 3F 1E 0C 0C 0C
Z 6 3F 3F 07 0E 1C 38 3F 3F
'@

Add-Type -TypeDefinition @'
using System; using System.Collections.Generic; using System.IO; using System.Text;

public class PixelFontBuilder
{
    class Glyph { public int Advance; public List<int[]> Rects = new List<int[]>(); }
    readonly List<Glyph> glyphs = new List<Glyph>();
    readonly SortedDictionary<int, int> map = new SortedDictionary<int, int>();
    readonly int cell;

    public PixelFontBuilder(int cellSize, int spaceCells)
    {
        cell = cellSize;
        var missing = new Glyph { Advance = 6 * cell };
        missing.Rects.Add(new[] { 0, 0, 5 * cell, cell }); missing.Rects.Add(new[] { 0, 6 * cell, 5 * cell, 7 * cell });
        missing.Rects.Add(new[] { 0, cell, cell, 6 * cell }); missing.Rects.Add(new[] { 4 * cell, cell, 5 * cell, 6 * cell });
        glyphs.Add(missing);
        glyphs.Add(new Glyph { Advance = spaceCells * cell }); map[32] = 1; map[160] = 1;
    }

    /// rows: bit patterns, top first. trim: drop empty columns either side (proportional width).
    public void Add(int code, int width, int capRows, int[] rows, bool trim)
    {
        int left = 0, right = width - 1;
        if (trim)
        {
            int all = 0; foreach (int r in rows) all |= r;
            while (left < width - 1 && (all >> (width - 1 - left) & 1) == 0) left++;
            while (right > left && (all >> (width - 1 - right) & 1) == 0) right--;
        }
        var g = new Glyph { Advance = (right - left + 2) * cell };
        for (int y = 0; y < rows.Length; y++)
            for (int x = left; x <= right; x++)
            {
                if ((rows[y] >> (width - 1 - x) & 1) == 0) continue;
                int start = x; while (x <= right && (rows[y] >> (width - 1 - x) & 1) == 1) x++;
                int top = (capRows - y) * cell;
                g.Rects.Add(new[] { (start - left) * cell, top - cell, (x - left) * cell, top });
            }
        map[code] = glyphs.Count; glyphs.Add(g);
    }

    public void Alias(int code, int existing) { map[code] = map[existing]; }

    class W
    {
        public MemoryStream S = new MemoryStream();
        public W U8(int v) { S.WriteByte((byte)v); return this; }
        public W U16(int v) { return U8(v >> 8 & 255).U8(v & 255); }
        public W U32(long v) { return U16((int)(v >> 16 & 0xFFFF)).U16((int)(v & 0xFFFF)); }
        public W Raw(byte[] b) { S.Write(b, 0, b.Length); return this; }
        public byte[] Done() { while (S.Length % 4 != 0) U8(0); return S.ToArray(); }
    }

    static uint Sum(byte[] b) { uint s = 0; for (int i = 0; i + 3 < b.Length; i += 4) s += (uint)(b[i] << 24 | b[i + 1] << 16 | b[i + 2] << 8 | b[i + 3]); return s; }

    public void Save(string path, string family, int ascent, int descent, int capHeight)
    {
        const int em = 1000;
        var glyf = new W(); var loca = new W(); var hmtx = new W();
        int xMax = 0, yMin = 0, yMax = 0, maxPoints = 0, maxContours = 0, maxAdvance = 0;
        foreach (var g in glyphs)
        {
            loca.U32(glyf.S.Length);
            int gx0 = int.MaxValue, gy0 = int.MaxValue, gx1 = int.MinValue, gy1 = int.MinValue;
            foreach (var r in g.Rects) { gx0 = Math.Min(gx0, r[0]); gy0 = Math.Min(gy0, r[1]); gx1 = Math.Max(gx1, r[2]); gy1 = Math.Max(gy1, r[3]); }
            hmtx.U16(g.Advance).U16(g.Rects.Count == 0 ? 0 : gx0);
            maxAdvance = Math.Max(maxAdvance, g.Advance);
            if (g.Rects.Count == 0) continue;
            xMax = Math.Max(xMax, gx1); yMin = Math.Min(yMin, gy0); yMax = Math.Max(yMax, gy1);
            maxContours = Math.Max(maxContours, g.Rects.Count); maxPoints = Math.Max(maxPoints, g.Rects.Count * 4);
            glyf.U16(g.Rects.Count).U16(gx0).U16(gy0).U16(gx1).U16(gy1);
            for (int i = 0; i < g.Rects.Count; i++) glyf.U16(i * 4 + 3);
            glyf.U16(0);
            for (int i = 0; i < g.Rects.Count * 4; i++) glyf.U8(1);
            var xs = new List<int>(); var ys = new List<int>();
            foreach (var r in g.Rects) { xs.AddRange(new[] { r[0], r[0], r[2], r[2] }); ys.AddRange(new[] { r[1], r[3], r[3], r[1] }); }
            int p = 0; foreach (int v in xs) { glyf.U16(v - p); p = v; }
            p = 0; foreach (int v in ys) { glyf.U16(v - p); p = v; }
            while (glyf.S.Length % 4 != 0) glyf.U8(0);
        }
        loca.U32(glyf.S.Length);

        int seg = map.Count + 1, pow = 1, log = 0; while (pow * 2 <= seg) { pow *= 2; log++; }
        var sub = new W(); sub.U16(4).U16(16 + seg * 8).U16(0).U16(seg * 2).U16(pow * 2).U16(log).U16(seg * 2 - pow * 2);
        foreach (var c in map.Keys) sub.U16(c); sub.U16(0xFFFF).U16(0);
        foreach (var c in map.Keys) sub.U16(c); sub.U16(0xFFFF);
        foreach (var c in map) sub.U16(c.Value - c.Key & 0xFFFF); sub.U16(1);
        for (int i = 0; i < seg; i++) sub.U16(0);
        var cmap = new W(); cmap.U16(0).U16(2).U16(0).U16(3).U32(20).U16(3).U16(1).U32(20).Raw(sub.S.ToArray());

        int first = 0xFFFF, last = 0; foreach (int c in map.Keys) { first = Math.Min(first, c); last = Math.Max(last, c); }
        var head = new W(); head.U32(0x10000).U32(0x10000).U32(0).U32(0x5F0F3CF5).U16(3).U16(em).U32(0).U32(3800000000L).U32(0).U32(3800000000L)
            .U16(0).U16(yMin).U16(xMax).U16(yMax).U16(0).U16(8).U16(2).U16(1).U16(0);
        var hhea = new W(); hhea.U32(0x10000).U16(ascent).U16(-descent).U16(0).U16(maxAdvance).U16(0).U16(0).U16(xMax).U16(1).U16(0).U16(0)
            .U16(0).U16(0).U16(0).U16(0).U16(0).U16(glyphs.Count);
        var maxp = new W(); maxp.U32(0x10000).U16(glyphs.Count).U16(maxPoints).U16(maxContours).U16(0).U16(0).U16(2).U16(0).U16(0).U16(0).U16(0).U16(0).U16(0).U16(0).U16(0);
        var os2 = new W(); os2.U16(3).U16(5 * cell).U16(400).U16(5).U16(0).U16(650).U16(600).U16(0).U16(75).U16(650).U16(600).U16(0).U16(350).U16(cell).U16(3 * cell).U16(0)
            .Raw(new byte[10]).U32(3).U32(0).U32(0).U32(0).Raw(Encoding.ASCII.GetBytes("SCAN")).U16(0x40).U16(first).U16(last)
            .U16(ascent).U16(-descent).U16(0).U16(ascent).U16(descent).U32(1).U32(0).U16(5 * cell).U16(capHeight).U16(0).U16(32).U16(1);
        var post = new W(); post.U32(0x30000).U32(0).U16(-cell).U16(cell).U32(0).U32(0).U32(0).U32(0).U32(0);

        string ps = family.Replace(" ", ""); var names = new SortedDictionary<int, string> { { 1, family }, { 2, "Regular" }, { 3, ps + "-1.0" }, { 4, family }, { 5, "Version 1.0" }, { 6, ps } };
        var strings = new W(); var name = new W(); name.U16(0).U16(names.Count).U16(6 + names.Count * 12);
        foreach (var n in names) { var b = Encoding.BigEndianUnicode.GetBytes(n.Value); name.U16(3).U16(1).U16(0x409).U16(n.Key).U16(b.Length).U16((int)strings.S.Length); strings.Raw(b); }
        name.Raw(strings.S.ToArray());

        var tables = new SortedDictionary<string, byte[]>(StringComparer.Ordinal) {
            { "OS/2", os2.Done() }, { "cmap", cmap.Done() }, { "glyf", glyf.Done() }, { "head", head.Done() }, { "hhea", hhea.Done() },
            { "hmtx", hmtx.Done() }, { "loca", loca.Done() }, { "maxp", maxp.Done() }, { "name", name.Done() }, { "post", post.Done() } };
        int count = tables.Count; pow = 1; log = 0; while (pow * 2 <= count) { pow *= 2; log++; }
        var file = new W(); file.U32(0x10000).U16(count).U16(pow * 16).U16(log).U16(count * 16 - pow * 16);
        int offset = 12 + count * 16, headOffset = 0;
        foreach (var t in tables) { if (t.Key == "head") headOffset = offset; file.Raw(Encoding.ASCII.GetBytes(t.Key)).U32(Sum(t.Value)).U32(offset).U32(t.Value.Length); offset += t.Value.Length; }
        foreach (var t in tables) file.Raw(t.Value);
        var all = file.S.ToArray(); uint adjust = unchecked(0xB1B0AFBA - Sum(all));
        for (int i = 0; i < 4; i++) all[headOffset + 8 + i] = (byte)(adjust >> (24 - 8 * i));
        File.WriteAllBytes(path, all);
    }
}
'@

function Get-Code([string]$token) { if ($token.Length -eq 1) { [int][char]$token } else { [Convert]::ToInt32($token, 16) } }
function Get-Rows($parts) { [int[]]@($parts | ForEach-Object { [Convert]::ToInt32($_, 16) }) }

New-Item -ItemType Directory -Force $OutDir | Out-Null
$OutDir = (Resolve-Path $OutDir).Path

$text = New-Object PixelFontBuilder 100, 4
foreach ($line in ($textGlyphs -split "`r?`n" | Where-Object { $_ })) {
    $parts = $line.Trim() -split ' +'
    $digit = $parts[0] -match '^\d$'  # digits keep one width, so amounts line up
    $text.Add((Get-Code $parts[0]), 5, 7, (Get-Rows $parts[1..($parts.Count - 1)]), -not $digit)
}
$text.Save((Join-Path $OutDir 'scancade_pixel.ttf'), 'Scancade Pixel', 900, 300, 700)

$title = New-Object PixelFontBuilder 90, 4
foreach ($line in ($titleGlyphs -split "`r?`n" | Where-Object { $_ })) {
    $parts = $line.Trim() -split ' +'
    $title.Add((Get-Code $parts[0]), [int]$parts[1], 8, (Get-Rows $parts[2..($parts.Count - 1)]), $false)
}
foreach ($c in 65..90) { $title.Alias($c + 32, $c) }
$title.Alias(0x2019, 39)
$title.Save((Join-Path $OutDir 'scancade_title.ttf'), 'Scancade Title', 850, 200, 720)

Get-ChildItem $OutDir -Filter *.ttf | ForEach-Object { "{0}  {1:N1} KB" -f $_.Name, ($_.Length / 1KB) }
