namespace HotelGTV.Server;

public sealed class PropertyConfig
{
    public string HotelName { get; set; } = "THE GRANDVIEW INN";
    public string Tagline { get; set; } = "Boutique Hospitality & Suites";
    public string AccentColor { get; set; } = "#D4A853";
    public string DefaultGreeting { get; set; } = "Welcome to your stay";
    public string Announcement { get; set; } = "Complimentary hot breakfast is served daily 6:30 AM – 10:00 AM in the Lobby Lounge.";
    public string CheckoutTime { get; set; } = "11:00 AM";
    public string FrontDeskPhone { get; set; } = "Dial 0";
    public string WifiSsid { get; set; } = "Grandview-Guest";
    public string WifiPassword { get; set; } = "Relax2026";
    public string StaffPin { get; set; } = "";
    public bool PinCustomized { get; set; } = false;
    public bool HasWallpaper { get; set; } = false;
    public bool HasLogo { get; set; } = false;
    public long MediaVersion { get; set; } = 0;
    public long ConfigVersion { get; set; } = 1;
    public List<string> ApprovedApps { get; set; } = new()
    {
        "com.google.android.youtube.tv",
        "com.netflix.ninja",
        "com.amazon.amazonvideo.livingroom",
        "com.disney.disneyplus",
        "com.wbd.stream",
        "com.hulu.livingroomplus",
        "com.apple.atve.androidtv.appletv",
        "com.cbs.ott",
        "com.peacocktv.peacockandroid",
        "com.spotify.tv.android",
        "com.plexapp.android",
        "org.jellyfin.androidtv",
        "com.google.android.youtube.tvmusic",
        "com.tubitv",
        "tv.pluto.android"
    };
    public List<InfoCard> InfoCards { get; set; } = new()
    {
        new InfoCard
        {
            Title = "Complimentary Breakfast",
            Subtitle = "Daily 6:30 AM – 10:00 AM  •  Lobby Lounge",
            Body = "Fresh brewed coffee, hot waffle bar, seasonal fruit, yogurt parfaits, and grab-and-go breakfast bags available every morning."
        },
        new InfoCard
        {
            Title = "Pool, Spa & Fitness Center",
            Subtitle = "Open 6:00 AM – 10:00 PM  •  1st Floor East Wing",
            Body = "Heated indoor pool, hot tub, and 24-hour keycard fitness studio. Fresh pool towels are provided poolside."
        },
        new InfoCard
        {
            Title = "Wi-Fi & Casting Help",
            Subtitle = "High-Speed Fiber  •  No Portal Login Needed",
            Body = "Scan the QR code on the home screen with your phone camera to connect automatically. Once connected, tap the Cast icon in YouTube, Netflix, or Spotify to stream directly to your room TV."
        },
        new InfoCard
        {
            Title = "Checkout & Guest Privacy",
            Subtitle = "Standard Checkout: 11:00 AM  •  Express Checkout Available",
            Body = "Need a late checkout? Dial 0 for the Front Desk. For your privacy, please sign out of personal streaming accounts or select Privacy Reset before departing."
        }
    };
}

public sealed class InfoCard
{
    public string Title { get; set; } = "";
    public string Subtitle { get; set; } = "";
    public string Body { get; set; } = "";
}

public sealed class RoomState
{
    public string RoomNumber { get; set; } = "204";
    public string GuestName { get; set; } = "";
    public string CustomGreeting { get; set; } = "";
    public string CheckoutOverride { get; set; } = "";
    public GuestMessage? ActiveMessage { get; set; }

    // Housekeeping status: CleanReady | Occupied | NeedsCleaning | Maintenance
    public string HousekeepingStatus { get; set; } = "CleanReady";
    public string HousekeepingNote { get; set; } = "";
    public DateTimeOffset? HousekeepingUpdatedUtc { get; set; }

    // Live telemetry from TV heartbeat
    public string DeviceId { get; set; } = "";
    public string DeviceModel { get; set; } = "";
    public string IpAddress { get; set; } = "";
    public string AndroidVersion { get; set; } = "";
    public int RamUsedPct { get; set; }
    public string DiskFreeGb { get; set; } = "";
    public string Uptime { get; set; } = "";
    public string AppVersion { get; set; } = "";
    public DateTimeOffset? LastSeenUtc { get; set; }
    public List<RemoteCommand> PendingCommands { get; set; } = new();
}

public sealed class GuestMessage
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..8];
    public string Title { get; set; } = "";
    public string Body { get; set; } = "";
    public DateTimeOffset SentUtc { get; set; } = DateTimeOffset.UtcNow;
}

public sealed class RemoteCommand
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..8];
    public string Type { get; set; } = "REFRESH_CONFIG"; // REFRESH_CONFIG | SHOW_MESSAGE | CHECKOUT_RESET | LAUNCH_APP
    public string Payload { get; set; } = "";
    public DateTimeOffset CreatedUtc { get; set; } = DateTimeOffset.UtcNow;
}

public sealed class DiscoveredApp
{
    public string PackageName { get; set; } = "";
    public string Label { get; set; } = "";
    public bool IsSystem { get; set; }
}

public sealed class HotelDatabase
{
    public PropertyConfig Property { get; set; } = new();
    public Dictionary<string, RoomState> Rooms { get; set; } = new(StringComparer.OrdinalIgnoreCase);
    public Dictionary<string, DiscoveredApp> KnownApps { get; set; } = new(StringComparer.OrdinalIgnoreCase);
}

public sealed class HeartbeatRequest
{
    public string DeviceId { get; set; } = "";
    public string RoomNumber { get; set; } = "204";
    public string DeviceModel { get; set; } = "";
    public string IpAddress { get; set; } = "";
    public string AndroidVersion { get; set; } = "";
    public int RamUsedPct { get; set; }
    public string DiskFreeGb { get; set; } = "";
    public string Uptime { get; set; } = "";
    public string AppVersion { get; set; } = "";
    public List<DiscoveredApp>? InstalledApps { get; set; }
}

public sealed class RoomUpdateRequest
{
    public string? GuestName { get; set; }
    public string? CustomGreeting { get; set; }
    public string? CheckoutOverride { get; set; }
}

public sealed class SendMessageRequest
{
    public string Title { get; set; } = "Front Desk Notice";
    public string Body { get; set; } = "";
}

public sealed class HousekeepingRequest
{
    public string Status { get; set; } = "CleanReady"; // CleanReady | NeedsCleaning | Maintenance | Occupied
    public string Note { get; set; } = "";
}

public sealed class TvConfigResponse
{
    public string HotelName { get; set; } = "";
    public string Tagline { get; set; } = "";
    public string AccentColor { get; set; } = "#D4A853";
    public string RoomNumber { get; set; } = "204";
    public string GuestName { get; set; } = "";
    public string WelcomeHeadline { get; set; } = "";
    public string Announcement { get; set; } = "";
    public string CheckoutTime { get; set; } = "";
    public string FrontDeskPhone { get; set; } = "";
    public string WifiSsid { get; set; } = "";
    public string WifiPassword { get; set; } = "";
    public string WifiQrPath { get; set; } = "";
    public string WallpaperPath { get; set; } = "";
    public string LogoPath { get; set; } = "";
    public string StaffPinHash { get; set; } = "";
    public int StaffPinLength { get; set; } = 6;
    public long ConfigVersion { get; set; }
    public List<string> ApprovedApps { get; set; } = new();
    public List<InfoCard> InfoCards { get; set; } = new();
    public GuestMessage? ActiveMessage { get; set; }
}
