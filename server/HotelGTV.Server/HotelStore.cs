using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace HotelGTV.Server;

public sealed class HotelStore
{
    private static readonly HashSet<string> WeakPins = new(StringComparer.Ordinal)
    {
        "0000", "1111", "1234", "2222", "3333", "4321", "4444", "5555",
        "6666", "7777", "8888", "9999", "000000", "111111", "123456", "654321"
    };
    private readonly string _dataPath;
    private readonly string _mediaDir;
    private readonly object _lock = new();
    private readonly JsonSerializerOptions _jsonOpts = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true
    };
    private HotelDatabase _db;

    private static readonly Dictionary<string, string> FriendlyDefaults = new(StringComparer.OrdinalIgnoreCase)
    {
        ["org.jellyfin.androidtv"] = "Jellyfin",
        ["com.google.android.youtube.tv"] = "YouTube",
        ["com.google.android.youtube.tvmusic"] = "YouTube Music",
        ["com.disney.disneyplus"] = "Disney+",
        ["com.amazon.amazonvideo.livingroom"] = "Prime Video",
        ["com.watchvelocity.android"] = "Pepperbox TV",
        ["com.netflix.ninja"] = "Netflix",
        ["com.plexapp.android"] = "Plex",
        ["com.hulu.livingroomplus"] = "Hulu",
        ["com.wbd.stream"] = "Max",
        ["com.peacocktv.peacockandroid"] = "Peacock",
        ["com.apple.atve.androidtv.appletv"] = "Apple TV",
        ["com.cbs.ott"] = "Paramount+",
        ["com.google.android.youtube.tvunplugged"] = "YouTube TV",
        ["com.spotify.tv.android"] = "Spotify",
        ["com.tubitv"] = "Tubi",
        ["tv.pluto.android"] = "Pluto TV",
        ["com.tcl.browser"] = "Web Browser",
        ["com.cxinventor.file.explorer"] = "Cx File Explorer"
    };

    public HotelStore(string contentRoot)
    {
        var dir = Path.Combine(contentRoot, "data");
        _mediaDir = Path.Combine(dir, "media");
        Directory.CreateDirectory(dir);
        Directory.CreateDirectory(_mediaDir);
        _dataPath = Path.Combine(dir, "hotel_state.json");
        _db = LoadOrCreate();
        EnsureValidPin();
        SyncMediaFlags();
    }

    public static string GenerateRandomPin(int digits = 6)
    {
        int min = (int)Math.Pow(10, digits - 1);
        int max = (int)Math.Pow(10, digits);
        while (true)
        {
            var pin = RandomNumberGenerator.GetInt32(min, max).ToString();
            if (!WeakPins.Contains(pin)) return pin;
        }
    }

    public static bool IsValidCustomPin(string? pin, out string error)
    {
        if (string.IsNullOrWhiteSpace(pin))
        {
            error = "Staff PIN is required (4 to 8 digits).";
            return false;
        }
        var p = pin.Trim();
        if (p.Length < 4 || p.Length > 8 || !p.All(char.IsDigit))
        {
            error = "Staff PIN must be 4 to 8 numeric digits.";
            return false;
        }
        if (WeakPins.Contains(p))
        {
            error = "Please choose a stronger custom PIN (common defaults like 1234 or 0000 are blocked).";
            return false;
        }
        error = "";
        return true;
    }

    public static string ComputePinHash(string pin)
    {
        var bytes = SHA256.HashData(Encoding.UTF8.GetBytes("hotelgtv:" + pin.Trim()));
        return Convert.ToHexString(bytes).ToLowerInvariant();
    }

    private void EnsureValidPin()
    {
        lock (_lock)
        {
            var envPin = Environment.GetEnvironmentVariable("HOTELGTV_STAFF_PIN")?.Trim();
            if (!string.IsNullOrEmpty(envPin) && IsValidCustomPin(envPin, out _))
            {
                _db.Property.StaffPin = envPin;
                _db.Property.PinCustomized = true;
                SaveLocked(_db);
                return;
            }

            if (string.IsNullOrWhiteSpace(_db.Property.StaffPin)
                || WeakPins.Contains(_db.Property.StaffPin.Trim())
                || !_db.Property.StaffPin.All(char.IsDigit)
                || _db.Property.StaffPin.Length < 4)
            {
                _db.Property.StaffPin = GenerateRandomPin(6);
                _db.Property.PinCustomized = false;
                _db.Property.ConfigVersion++;
                SaveLocked(_db);
            }
        }
    }

    private HotelDatabase LoadOrCreate()
    {
        if (File.Exists(_dataPath))
        {
            try
            {
                var json = File.ReadAllText(_dataPath);
                var loaded = JsonSerializer.Deserialize<HotelDatabase>(json, _jsonOpts);
                if (loaded != null)
                {
                    loaded.KnownApps ??= new Dictionary<string, DiscoveredApp>(StringComparer.OrdinalIgnoreCase);
                    return loaded;
                }
            }
            catch
            {
            }
        }

        var db = new HotelDatabase();
        db.Rooms["101"] = new RoomState { RoomNumber = "101", GuestName = "" };
        db.Rooms["204"] = new RoomState { RoomNumber = "204", GuestName = "" };
        db.Rooms["305"] = new RoomState { RoomNumber = "305", GuestName = "VIP Suite" };
        SaveLocked(db);
        return db;
    }

    private void SyncMediaFlags()
    {
        lock (_lock)
        {
            _db.Property.HasWallpaper = GetMediaFileLocked("wallpaper") != null;
            _db.Property.HasLogo = GetMediaFileLocked("logo") != null;
            SaveLocked(_db);
        }
    }

    private void SaveLocked(HotelDatabase db)
    {
        var json = JsonSerializer.Serialize(db, _jsonOpts);
        File.WriteAllText(_dataPath, json);
    }

    public PropertyConfig GetProperty()
    {
        lock (_lock) return _db.Property;
    }

    public PropertyConfig UpdateProperty(PropertyConfig incoming)
    {
        lock (_lock)
        {
            var nextVer = _db.Property.ConfigVersion + 1;
            incoming.ConfigVersion = nextVer;
            incoming.HasWallpaper = GetMediaFileLocked("wallpaper") != null;
            incoming.HasLogo = GetMediaFileLocked("logo") != null;
            incoming.MediaVersion = _db.Property.MediaVersion;
            if (string.IsNullOrWhiteSpace(incoming.AccentColor)) incoming.AccentColor = "#D4A853";

            var newPin = (incoming.StaffPin ?? "").Trim();
            if (string.IsNullOrEmpty(newPin))
            {
                incoming.StaffPin = _db.Property.StaffPin;
                incoming.PinCustomized = _db.Property.PinCustomized;
            }
            else if (!IsValidCustomPin(newPin, out var err))
            {
                throw new ArgumentException(err);
            }
            else
            {
                incoming.StaffPin = newPin;
                incoming.PinCustomized = !string.Equals(newPin, _db.Property.StaffPin, StringComparison.Ordinal)
                    || _db.Property.PinCustomized;
            }

            _db.Property = incoming;

            NotifyAllRoomsLocked(nextVer);
            SaveLocked(_db);
            return _db.Property;
        }
    }

    public List<object> GetAppCatalogForUi()
    {
        lock (_lock)
        {
            var approvedSet = new HashSet<string>(_db.Property.ApprovedApps, StringComparer.OrdinalIgnoreCase);
            var merged = new Dictionary<string, (string Label, bool Installed, bool IsSystem)>(StringComparer.OrdinalIgnoreCase);

            foreach (var kv in FriendlyDefaults)
            {
                merged[kv.Key] = (kv.Value, false, false);
            }
            foreach (var kv in _db.KnownApps)
            {
                var label = string.IsNullOrWhiteSpace(kv.Value.Label) ? kv.Key : kv.Value.Label;
                merged[kv.Key] = (label, true, kv.Value.IsSystem);
            }
            foreach (var pkg in _db.Property.ApprovedApps)
            {
                if (!merged.ContainsKey(pkg))
                {
                    merged[pkg] = (pkg, false, false);
                }
            }

            return merged
                .Select(kv => (object)new
                {
                    packageName = kv.Key,
                    label = kv.Value.Label,
                    installedOnTv = kv.Value.Installed,
                    isSystem = kv.Value.IsSystem,
                    approved = approvedSet.Contains(kv.Key)
                })
                .OrderByDescending(x => ((dynamic)x).installedOnTv)
                .ThenByDescending(x => ((dynamic)x).approved)
                .ThenBy(x => (string)((dynamic)x).label, StringComparer.OrdinalIgnoreCase)
                .ToList();
        }
    }

    public (string Path, string ContentType)? GetMedia(string slot)
    {
        lock (_lock)
        {
            var path = GetMediaFileLocked(slot);
            if (path == null) return null;
            var ext = Path.GetExtension(path).ToLowerInvariant();
            var ct = ext switch
            {
                ".png" => "image/png",
                ".webp" => "image/webp",
                _ => "image/jpeg"
            };
            return (path, ct);
        }
    }

    public PropertyConfig SaveMedia(string slot, byte[] bytes, string fileName)
    {
        lock (_lock)
        {
            DeleteMediaFilesLocked(slot);
            var ext = Path.GetExtension(fileName ?? "").ToLowerInvariant();
            if (ext != ".png" && ext != ".jpg" && ext != ".jpeg" && ext != ".webp") ext = ".jpg";
            var outPath = Path.Combine(_mediaDir, slot + ext);
            File.WriteAllBytes(outPath, bytes);

            _db.Property.MediaVersion++;
            _db.Property.ConfigVersion++;
            _db.Property.HasWallpaper = GetMediaFileLocked("wallpaper") != null;
            _db.Property.HasLogo = GetMediaFileLocked("logo") != null;
            NotifyAllRoomsLocked(_db.Property.ConfigVersion);
            SaveLocked(_db);
            return _db.Property;
        }
    }

    public PropertyConfig DeleteMedia(string slot)
    {
        lock (_lock)
        {
            DeleteMediaFilesLocked(slot);
            _db.Property.MediaVersion++;
            _db.Property.ConfigVersion++;
            _db.Property.HasWallpaper = GetMediaFileLocked("wallpaper") != null;
            _db.Property.HasLogo = GetMediaFileLocked("logo") != null;
            NotifyAllRoomsLocked(_db.Property.ConfigVersion);
            SaveLocked(_db);
            return _db.Property;
        }
    }

    private string? GetMediaFileLocked(string slot)
    {
        foreach (var ext in new[] { ".png", ".jpg", ".jpeg", ".webp" })
        {
            var p = Path.Combine(_mediaDir, slot + ext);
            if (File.Exists(p)) return p;
        }
        return null;
    }

    private void DeleteMediaFilesLocked(string slot)
    {
        foreach (var ext in new[] { ".png", ".jpg", ".jpeg", ".webp" })
        {
            var p = Path.Combine(_mediaDir, slot + ext);
            if (File.Exists(p)) File.Delete(p);
        }
    }

    public List<object> GetRoomsSnapshot()
    {
        lock (_lock)
        {
            var now = DateTimeOffset.UtcNow;
            return _db.Rooms.Values
                .OrderBy(r => r.RoomNumber, StringComparer.OrdinalIgnoreCase)
                .Select(r => (object)new
                {
                    r.RoomNumber,
                    r.GuestName,
                    r.CustomGreeting,
                    r.CheckoutOverride,
                    r.ActiveMessage,
                    r.HousekeepingStatus,
                    r.HousekeepingNote,
                    r.HousekeepingUpdatedUtc,
                    r.DeviceId,
                    r.DeviceModel,
                    r.IpAddress,
                    r.AndroidVersion,
                    r.RamUsedPct,
                    r.DiskFreeGb,
                    r.Uptime,
                    r.AppVersion,
                    r.LastSeenUtc,
                    Online = r.LastSeenUtc.HasValue && (now - r.LastSeenUtc.Value).TotalSeconds <= 45,
                    PendingCommandCount = r.PendingCommands.Count
                })
                .ToList();
        }
    }

    public TvConfigResponse GetTvConfig(string roomNumber)
    {
        lock (_lock)
        {
            var room = GetOrCreateRoomLocked(roomNumber);
            var p = _db.Property;
            string headline;
            if (!string.IsNullOrWhiteSpace(room.CustomGreeting))
                headline = room.CustomGreeting.Trim();
            else if (!string.IsNullOrWhiteSpace(room.GuestName))
                headline = $"Welcome, {room.GuestName.Trim()}";
            else
                headline = $"{p.DefaultGreeting} — Room {room.RoomNumber}";

            var qrPath = $"/api/wifi-qr.png?v={p.ConfigVersion}";
            var wpPath = GetMediaFileLocked("wallpaper") != null ? $"/api/media/wallpaper?v={p.MediaVersion}" : "";
            var logoPath = GetMediaFileLocked("logo") != null ? $"/api/media/logo?v={p.MediaVersion}" : "";

            return new TvConfigResponse
            {
                HotelName = p.HotelName,
                Tagline = p.Tagline,
                AccentColor = p.AccentColor,
                RoomNumber = room.RoomNumber,
                GuestName = room.GuestName,
                WelcomeHeadline = headline,
                Announcement = p.Announcement,
                CheckoutTime = string.IsNullOrWhiteSpace(room.CheckoutOverride) ? p.CheckoutTime : room.CheckoutOverride,
                FrontDeskPhone = p.FrontDeskPhone,
                WifiSsid = p.WifiSsid,
                WifiPassword = p.WifiPassword,
                WifiQrPath = qrPath,
                WallpaperPath = wpPath,
                LogoPath = logoPath,
                StaffPinHash = ComputePinHash(p.StaffPin),
                StaffPinLength = p.StaffPin.Length,
                ConfigVersion = p.ConfigVersion,
                ApprovedApps = p.ApprovedApps,
                InfoCards = p.InfoCards,
                ActiveMessage = room.ActiveMessage
            };
        }
    }

    public object RecordHeartbeat(HeartbeatRequest req)
    {
        lock (_lock)
        {
            var roomNum = string.IsNullOrWhiteSpace(req.RoomNumber) ? "204" : req.RoomNumber.Trim();
            var room = GetOrCreateRoomLocked(roomNum);
            room.DeviceId = req.DeviceId;
            room.DeviceModel = req.DeviceModel;
            room.IpAddress = req.IpAddress;
            room.AndroidVersion = req.AndroidVersion;
            room.RamUsedPct = req.RamUsedPct;
            room.DiskFreeGb = req.DiskFreeGb;
            room.Uptime = req.Uptime;
            room.AppVersion = req.AppVersion;
            room.LastSeenUtc = DateTimeOffset.UtcNow;

            if (req.InstalledApps != null && req.InstalledApps.Count > 0)
            {
                foreach (var app in req.InstalledApps)
                {
                    if (string.IsNullOrWhiteSpace(app.PackageName)) continue;
                    if (app.PackageName.Equals("com.hotelgtv.shell", StringComparison.OrdinalIgnoreCase)) continue;
                    _db.KnownApps[app.PackageName] = new DiscoveredApp
                    {
                        PackageName = app.PackageName.Trim(),
                        Label = string.IsNullOrWhiteSpace(app.Label) ? app.PackageName.Trim() : app.Label.Trim(),
                        IsSystem = app.IsSystem
                    };
                }
            }

            var commands = room.PendingCommands.ToList();
            room.PendingCommands.Clear();
            SaveLocked(_db);

            return new
            {
                ok = true,
                configVersion = _db.Property.ConfigVersion,
                commands
            };
        }
    }

    public RoomState UpdateRoom(string roomNumber, RoomUpdateRequest req)
    {
        lock (_lock)
        {
            var room = GetOrCreateRoomLocked(roomNumber);
            if (req.GuestName != null)
            {
                room.GuestName = req.GuestName.Trim();
                if (!string.IsNullOrEmpty(room.GuestName))
                {
                    room.HousekeepingStatus = "Occupied";
                    room.HousekeepingNote = "";
                    room.HousekeepingUpdatedUtc = DateTimeOffset.UtcNow;
                }
            }
            if (req.CustomGreeting != null) room.CustomGreeting = req.CustomGreeting.Trim();
            if (req.CheckoutOverride != null) room.CheckoutOverride = req.CheckoutOverride.Trim();

            _db.Property.ConfigVersion++;
            EnqueueCommandLocked(room, "REFRESH_CONFIG", _db.Property.ConfigVersion.ToString());
            SaveLocked(_db);
            return room;
        }
    }

    public GuestMessage SendRoomMessage(string roomNumber, SendMessageRequest req)
    {
        lock (_lock)
        {
            var room = GetOrCreateRoomLocked(roomNumber);
            var msg = new GuestMessage
            {
                Title = string.IsNullOrWhiteSpace(req.Title) ? "Front Desk Notice" : req.Title.Trim(),
                Body = req.Body.Trim(),
                SentUtc = DateTimeOffset.UtcNow
            };
            room.ActiveMessage = msg;
            EnqueueCommandLocked(room, "SHOW_MESSAGE", JsonSerializer.Serialize(msg));
            SaveLocked(_db);
            return msg;
        }
    }

    public void DismissRoomMessage(string roomNumber)
    {
        lock (_lock)
        {
            var room = GetOrCreateRoomLocked(roomNumber);
            room.ActiveMessage = null;
            SaveLocked(_db);
        }
    }

    public RoomState CheckoutRoom(string roomNumber)
    {
        lock (_lock)
        {
            var room = GetOrCreateRoomLocked(roomNumber);
            room.GuestName = "";
            room.CustomGreeting = "";
            room.CheckoutOverride = "";
            room.ActiveMessage = null;
            room.HousekeepingStatus = "NeedsCleaning";
            room.HousekeepingNote = "Guest checked out — awaiting housekeeping";
            room.HousekeepingUpdatedUtc = DateTimeOffset.UtcNow;
            _db.Property.ConfigVersion++;
            EnqueueCommandLocked(room, "CHECKOUT_RESET", "");
            EnqueueCommandLocked(room, "REFRESH_CONFIG", _db.Property.ConfigVersion.ToString());
            SaveLocked(_db);
            return room;
        }
    }

    public RoomState SetHousekeepingStatus(string roomNumber, HousekeepingRequest req)
    {
        lock (_lock)
        {
            var room = GetOrCreateRoomLocked(roomNumber);
            var status = string.IsNullOrWhiteSpace(req.Status) ? "CleanReady" : req.Status.Trim();
            room.HousekeepingStatus = status;
            room.HousekeepingNote = (req.Note ?? "").Trim();
            room.HousekeepingUpdatedUtc = DateTimeOffset.UtcNow;

            if (status.Equals("CleanReady", StringComparison.OrdinalIgnoreCase))
            {
                room.GuestName = "";
                room.CustomGreeting = "";
                room.CheckoutOverride = "";
                room.ActiveMessage = null;
                _db.Property.ConfigVersion++;
                EnqueueCommandLocked(room, "REFRESH_CONFIG", _db.Property.ConfigVersion.ToString());
            }

            SaveLocked(_db);
            return room;
        }
    }

    public void QueueCommand(string roomNumber, string type, string payload)
    {
        lock (_lock)
        {
            var room = GetOrCreateRoomLocked(roomNumber);
            EnqueueCommandLocked(room, type, payload);
            SaveLocked(_db);
        }
    }

    private void NotifyAllRoomsLocked(long version)
    {
        foreach (var room in _db.Rooms.Values)
        {
            EnqueueCommandLocked(room, "REFRESH_CONFIG", version.ToString());
        }
    }

    private RoomState GetOrCreateRoomLocked(string roomNumber)
    {
        var key = string.IsNullOrWhiteSpace(roomNumber) ? "204" : roomNumber.Trim();
        if (!_db.Rooms.TryGetValue(key, out var room))
        {
            room = new RoomState { RoomNumber = key };
            _db.Rooms[key] = room;
        }
        return room;
    }

    private static void EnqueueCommandLocked(RoomState room, string type, string payload)
    {
        if (type == "REFRESH_CONFIG")
        {
            room.PendingCommands.RemoveAll(c => c.Type == "REFRESH_CONFIG");
        }
        room.PendingCommands.Add(new RemoteCommand
        {
            Type = type,
            Payload = payload
        });
    }
}
