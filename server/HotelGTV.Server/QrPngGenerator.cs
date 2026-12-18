using System.Buffers.Binary;
using System.IO.Compression;
using System.Text;

namespace HotelGTV.Server;

/// <summary>
/// Zero-dependency ISO/IEC 18004 QR Code (Byte mode, EC Level M, Versions 1-6) PNG generator.
/// </summary>
public static class QrPngGenerator
{
    private readonly record struct QrSpec(int Version, int Size, int TotalDataCw, int Blocks, int DataPerBlock, int EcPerBlock, int AlignPos);

    private static readonly QrSpec[] Specs =
    {
        new(1, 21, 16,  1, 16, 10, 0),
        new(2, 25, 28,  1, 28, 16, 18),
        new(3, 29, 44,  1, 44, 26, 22),
        new(4, 33, 64,  2, 32, 18, 26),
        new(5, 37, 86,  2, 43, 24, 30),
        new(6, 41, 108, 4, 27, 16, 34),
    };

    private static readonly byte[] GfExp = new byte[512];
    private static readonly byte[] GfLog = new byte[256];

    static QrPngGenerator()
    {
        int x = 1;
        for (int i = 0; i < 255; i++)
        {
            GfExp[i] = (byte)x;
            GfLog[x] = (byte)i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) GfExp[i] = GfExp[i - 255];
    }

    public static string BuildWifiPayload(string ssid, string password)
    {
        static string Esc(string s) => (s ?? "")
            .Replace("\\", "\\\\")
            .Replace(";", "\\;")
            .Replace(",", "\\,")
            .Replace(":", "\\:");

        if (string.IsNullOrEmpty(password))
            return $"WIFI:T:nopass;S:{Esc(ssid)};;";
        return $"WIFI:T:WPA;S:{Esc(ssid)};P:{Esc(password)};;";
    }

    public static byte[] RenderPng(string text, int scale = 8, int quietZone = 3)
    {
        var modules = EncodeMatrix(text);
        int n = modules.GetLength(0);
        int imgSize = (n + quietZone * 2) * scale;

        var raw = new byte[imgSize * (1 + imgSize)];
        for (int y = 0; y < imgSize; y++)
        {
            int rowStart = y * (1 + imgSize);
            raw[rowStart] = 0; // Filter None
            int my = y / scale - quietZone;
            for (int x = 0; x < imgSize; x++)
            {
                int mx = x / scale - quietZone;
                bool dark = mx >= 0 && mx < n && my >= 0 && my < n && modules[my, mx];
                raw[rowStart + 1 + x] = dark ? (byte)0x11 : (byte)0xFF;
            }
        }

        using var ms = new MemoryStream();
        // PNG signature
        ms.Write(new byte[] { 137, 80, 78, 71, 13, 10, 26, 10 });

        // IHDR: 8-bit grayscale (color type 0)
        var ihdr = new byte[13];
        BinaryPrimitives.WriteInt32BigEndian(ihdr.AsSpan(0, 4), imgSize);
        BinaryPrimitives.WriteInt32BigEndian(ihdr.AsSpan(4, 4), imgSize);
        ihdr[8] = 8; // bit depth
        ihdr[9] = 0; // grayscale
        WriteChunk(ms, "IHDR", ihdr);

        // IDAT
        byte[] compressed;
        using (var zms = new MemoryStream())
        {
            using (var zs = new ZLibStream(zms, CompressionLevel.Optimal, leaveOpen: true))
            {
                zs.Write(raw, 0, raw.Length);
            }
            compressed = zms.ToArray();
        }
        WriteChunk(ms, "IDAT", compressed);
        WriteChunk(ms, "IEND", Array.Empty<byte>());
        return ms.ToArray();
    }

    private static bool[,] EncodeMatrix(string text)
    {
        var payload = Encoding.UTF8.GetBytes(text);
        QrSpec spec = Specs[^1];
        bool found = false;
        foreach (var s in Specs)
        {
            if (payload.Length + 2 <= s.TotalDataCw)
            {
                spec = s;
                found = true;
                break;
            }
        }
        if (!found)
        {
            // Truncate safely if extraordinarily long
            payload = payload[..(spec.TotalDataCw - 2)];
        }

        // 1. Build data bit stream: Mode 0100 (Byte), 8-bit length, data, terminator, pad bytes
        var bits = new List<bool>(spec.TotalDataCw * 8);
        AppendBits(bits, 0b0100, 4);
        AppendBits(bits, payload.Length, 8);
        foreach (var b in payload) AppendBits(bits, b, 8);

        int capacityBits = spec.TotalDataCw * 8;
        int term = Math.Min(4, capacityBits - bits.Count);
        for (int i = 0; i < term; i++) bits.Add(false);
        while (bits.Count % 8 != 0) bits.Add(false);

        var dataBytes = new List<byte>(spec.TotalDataCw);
        for (int i = 0; i < bits.Count; i += 8)
        {
            byte b = 0;
            for (int j = 0; j < 8; j++)
            {
                if (bits[i + j]) b |= (byte)(1 << (7 - j));
            }
            dataBytes.Add(b);
        }

        byte[] padSeq = { 0xEC, 0x11 };
        int padIdx = 0;
        while (dataBytes.Count < spec.TotalDataCw)
        {
            dataBytes.Add(padSeq[padIdx++ & 1]);
        }

        // 2. Split into RS blocks & interleave data + EC codewords
        var dataBlocks = new byte[spec.Blocks][];
        var ecBlocks = new byte[spec.Blocks][];
        var gen = BuildGeneratorPoly(spec.EcPerBlock);
        for (int b = 0; b < spec.Blocks; b++)
        {
            var blk = new byte[spec.DataPerBlock];
            dataBytes.CopyTo(b * spec.DataPerBlock, blk, 0, spec.DataPerBlock);
            dataBlocks[b] = blk;
            ecBlocks[b] = ComputeRsRemainder(blk, gen);
        }

        var finalCodewords = new List<byte>(spec.TotalDataCw + spec.Blocks * spec.EcPerBlock);
        for (int i = 0; i < spec.DataPerBlock; i++)
            for (int b = 0; b < spec.Blocks; b++)
                finalCodewords.Add(dataBlocks[b][i]);
        for (int i = 0; i < spec.EcPerBlock; i++)
            for (int b = 0; b < spec.Blocks; b++)
                finalCodewords.Add(ecBlocks[b][i]);

        // 3. Place function patterns & evaluate all 8 masks
        int n = spec.Size;
        var baseMat = new bool[n, n];
        var isFunc = new bool[n, n];
        DrawFunctionPatterns(baseMat, isFunc, spec);
        DrawCodewords(baseMat, isFunc, finalCodewords, n);

        int bestMask = 0;
        int bestPenalty = int.MaxValue;
        bool[,] bestMat = baseMat;

        for (int mask = 0; mask < 8; mask++)
        {
            var candidate = (bool[,])baseMat.Clone();
            ApplyMask(candidate, isFunc, mask, n);
            DrawFormatBits(candidate, mask, n);
            int pen = ComputePenalty(candidate, n);
            if (pen < bestPenalty)
            {
                bestPenalty = pen;
                bestMask = mask;
                bestMat = candidate;
            }
        }
        _ = bestMask;
        return bestMat;
    }

    private static void DrawFunctionPatterns(bool[,] mat, bool[,] func, QrSpec spec)
    {
        int n = spec.Size;
        // Timing patterns
        for (int i = 0; i < n; i++)
        {
            SetFunc(mat, func, 6, i, (i & 1) == 0);
            SetFunc(mat, func, i, 6, (i & 1) == 0);
        }
        // 3 Finder patterns + separators
        DrawFinder(mat, func, 3, 3, n);
        DrawFinder(mat, func, n - 4, 3, n);
        DrawFinder(mat, func, 3, n - 4, n);

        // Alignment pattern (Versions 2-6)
        if (spec.AlignPos > 0)
        {
            DrawAlignment(mat, func, spec.AlignPos, spec.AlignPos);
        }

        // Reserve format info areas + dark module
        for (int i = 0; i <= 8; i++)
        {
            if (i != 6)
            {
                SetFunc(mat, func, 8, i, false);
                SetFunc(mat, func, i, 8, false);
            }
        }
        for (int i = n - 8; i < n; i++)
        {
            SetFunc(mat, func, 8, i, false);
            SetFunc(mat, func, i, 8, false);
        }
        SetFunc(mat, func, n - 8, 8, true); // Dark module
    }

    private static void DrawFinder(bool[,] mat, bool[,] func, int cy, int cx, int n)
    {
        for (int dy = -4; dy <= 4; dy++)
        {
            for (int dx = -4; dx <= 4; dx++)
            {
                int y = cy + dy, x = cx + dx;
                if (y < 0 || y >= n || x < 0 || x >= n) continue;
                int dist = Math.Max(Math.Abs(dx), Math.Abs(dy));
                bool dark = dist != 2 && dist != 4;
                SetFunc(mat, func, y, x, dark);
            }
        }
    }

    private static void DrawAlignment(bool[,] mat, bool[,] func, int cy, int cx)
    {
        for (int dy = -2; dy <= 2; dy++)
        {
            for (int dx = -2; dx <= 2; dx++)
            {
                int dist = Math.Max(Math.Abs(dx), Math.Abs(dy));
                SetFunc(mat, func, cy + dy, cx + dx, dist != 1);
            }
        }
    }

    private static void SetFunc(bool[,] mat, bool[,] func, int y, int x, bool dark)
    {
        mat[y, x] = dark;
        func[y, x] = true;
    }

    private static void DrawCodewords(bool[,] mat, bool[,] func, List<byte> codewords, int n)
    {
        int bitIdx = 0;
        int totalBits = codewords.Count * 8;
        bool upward = true;

        for (int right = n - 1; right >= 1; right -= 2)
        {
            if (right == 6) right = 5; // Skip vertical timing column
            for (int vert = 0; vert < n; vert++)
            {
                int y = upward ? (n - 1 - vert) : vert;
                for (int j = 0; j < 2; j++)
                {
                    int x = right - j;
                    if (func[y, x]) continue;
                    bool dark = false;
                    if (bitIdx < totalBits)
                    {
                        dark = ((codewords[bitIdx >> 3] >> (7 - (bitIdx & 7))) & 1) != 0;
                        bitIdx++;
                    }
                    mat[y, x] = dark;
                }
            }
            upward = !upward;
        }
    }

    private static void ApplyMask(bool[,] mat, bool[,] func, int mask, int n)
    {
        for (int y = 0; y < n; y++)
        {
            for (int x = 0; x < n; x++)
            {
                if (func[y, x]) continue;
                bool inv = mask switch
                {
                    0 => ((y + x) % 2) == 0,
                    1 => (y % 2) == 0,
                    2 => (x % 3) == 0,
                    3 => ((y + x) % 3) == 0,
                    4 => (((y / 2) + (x / 3)) % 2) == 0,
                    5 => ((y * x) % 2 + (y * x) % 3) == 0,
                    6 => ((((y * x) % 2) + ((y * x) % 3)) % 2) == 0,
                    7 => ((((y + x) % 2) + ((y * x) % 3)) % 2) == 0,
                    _ => false
                };
                if (inv) mat[y, x] = !mat[y, x];
            }
        }
    }

    private static void DrawFormatBits(bool[,] mat, int mask, int n)
    {
        // EC Level M = 00
        int data = (0b00 << 3) | (mask & 7);
        int rem = data;
        for (int i = 0; i < 10; i++)
            rem = (rem << 1) ^ (((rem >> 9) & 1) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;

        // Top-left copy
        for (int i = 0; i <= 5; i++) mat[8, i] = ((bits >> (14 - i)) & 1) != 0;
        mat[8, 7] = ((bits >> 8) & 1) != 0;
        mat[8, 8] = ((bits >> 7) & 1) != 0;
        mat[7, 8] = ((bits >> 6) & 1) != 0;
        for (int i = 9; i < 15; i++) mat[14 - i, 8] = ((bits >> (14 - i)) & 1) != 0;

        // Bottom-left & top-right copy
        for (int i = 0; i < 7; i++) mat[n - 1 - i, 8] = ((bits >> (14 - i)) & 1) != 0;
        for (int i = 7; i < 15; i++) mat[8, n - 15 + i] = ((bits >> (14 - i)) & 1) != 0;
        mat[n - 8, 8] = true;
    }

    private static int ComputePenalty(bool[,] mat, int n)
    {
        int penalty = 0;
        for (int y = 0; y < n; y++)
        {
            int run = 1;
            for (int x = 1; x < n; x++)
            {
                if (mat[y, x] == mat[y, x - 1]) { run++; if (run == 5) penalty += 3; else if (run > 5) penalty++; }
                else run = 1;
            }
        }
        for (int x = 0; x < n; x++)
        {
            int run = 1;
            for (int y = 1; y < n; y++)
            {
                if (mat[y, x] == mat[y - 1, x]) { run++; if (run == 5) penalty += 3; else if (run > 5) penalty++; }
                else run = 1;
            }
        }
        for (int y = 0; y < n - 1; y++)
            for (int x = 0; x < n - 1; x++)
                if (mat[y, x] == mat[y, x + 1] && mat[y, x] == mat[y + 1, x] && mat[y, x] == mat[y + 1, x + 1])
                    penalty += 3;
        return penalty;
    }

    private static byte[] BuildGeneratorPoly(int degree)
    {
        var poly = new byte[degree];
        poly[degree - 1] = 1;
        byte root = 1;
        for (int i = 0; i < degree; i++)
        {
            for (int j = 0; j < degree; j++)
            {
                poly[j] = GfMul(poly[j], root);
                if (j + 1 < degree) poly[j] ^= poly[j + 1];
            }
            root = GfMul(root, 2);
        }
        return poly;
    }

    private static byte[] ComputeRsRemainder(byte[] data, byte[] gen)
    {
        var rem = new byte[gen.Length];
        foreach (byte b in data)
        {
            byte factor = (byte)(b ^ rem[0]);
            Array.Copy(rem, 1, rem, 0, rem.Length - 1);
            rem[^1] = 0;
            for (int i = 0; i < gen.Length; i++)
                rem[i] ^= GfMul(gen[i], factor);
        }
        return rem;
    }

    private static byte GfMul(byte a, byte b)
    {
        if (a == 0 || b == 0) return 0;
        return GfExp[GfLog[a] + GfLog[b]];
    }

    private static void AppendBits(List<bool> bits, int val, int count)
    {
        for (int i = count - 1; i >= 0; i--)
            bits.Add(((val >> i) & 1) != 0);
    }

    private static void WriteChunk(Stream s, string type, byte[] data)
    {
        var lenBuf = new byte[4];
        BinaryPrimitives.WriteInt32BigEndian(lenBuf, data.Length);
        s.Write(lenBuf);

        var typeBytes = Encoding.ASCII.GetBytes(type);
        s.Write(typeBytes);
        s.Write(data);

        uint crc = Crc32(typeBytes, data);
        var crcBuf = new byte[4];
        BinaryPrimitives.WriteUInt32BigEndian(crcBuf, crc);
        s.Write(crcBuf);
    }

    private static uint Crc32(byte[] a, byte[] b)
    {
        uint crc = 0xFFFFFFFF;
        foreach (var x in a) crc = UpdateCrc(crc, x);
        foreach (var x in b) crc = UpdateCrc(crc, x);
        return crc ^ 0xFFFFFFFF;
    }

    private static uint UpdateCrc(uint crc, byte b)
    {
        crc ^= b;
        for (int i = 0; i < 8; i++)
            crc = (crc & 1) != 0 ? (crc >> 1) ^ 0xEDB88320 : crc >> 1;
        return crc;
    }
}
