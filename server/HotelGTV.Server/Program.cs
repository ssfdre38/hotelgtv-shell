using HotelGTV.Server;

var builder = WebApplication.CreateBuilder(args);
builder.WebHost.UseUrls("http://0.0.0.0:5080");

builder.Services.AddCors(o => o.AddDefaultPolicy(p =>
    p.AllowAnyOrigin().AllowAnyHeader().AllowAnyMethod()));

var store = new HotelStore(builder.Environment.ContentRootPath);
builder.Services.AddSingleton(store);
builder.Services.AddHostedService(sp => new LanDiscoveryService(sp.GetRequiredService<HotelStore>(), 5080));

var app = builder.Build();
app.UseCors();
app.UseDefaultFiles();
app.UseStaticFiles();

// Health check
app.MapGet("/api/health", (HotelStore s) =>
{
    var rooms = s.GetRoomsSnapshot();
    return Results.Ok(new
    {
        status = "ok",
        service = "HotelGTV.Server",
        serverTimeUtc = DateTimeOffset.UtcNow,
        totalRooms = rooms.Count
    });
});

// Property branding & global config
app.MapGet("/api/property", (HotelStore s) => Results.Ok(s.GetProperty()));
app.MapPut("/api/property", (PropertyConfig cfg, HotelStore s) =>
{
    try
    {
        return Results.Ok(s.UpdateProperty(cfg));
    }
    catch (ArgumentException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
});
app.MapGet("/api/apps/catalog", (HotelStore s) => Results.Ok(s.GetAppCatalogForUi()));

// Property media uploads (wallpaper & logo pushed to every connected TV)
app.MapGet("/api/media/{slot}", (string slot, HotelStore s) =>
{
    if (slot != "wallpaper" && slot != "logo") return Results.NotFound();
    var m = s.GetMedia(slot);
    if (m == null) return Results.NotFound();
    return Results.File(m.Value.Path, m.Value.ContentType);
});

app.MapPost("/api/media/{slot}", async (string slot, HttpRequest req, HotelStore s) =>
{
    if (slot != "wallpaper" && slot != "logo") return Results.BadRequest(new { error = "Invalid slot" });

    byte[] bytes;
    string fileName = slot + ".jpg";

    if (req.HasFormContentType)
    {
        var form = await req.ReadFormAsync();
        var file = form.Files.GetFile("file") ?? form.Files.FirstOrDefault();
        if (file == null || file.Length == 0) return Results.BadRequest(new { error = "No image uploaded" });
        if (file.Length > 12 * 1024 * 1024) return Results.BadRequest(new { error = "Max image size is 12 MB" });
        fileName = file.FileName;
        using var ms = new MemoryStream();
        await file.CopyToAsync(ms);
        bytes = ms.ToArray();
    }
    else
    {
        using var ms = new MemoryStream();
        await req.Body.CopyToAsync(ms);
        bytes = ms.ToArray();
        if (bytes.Length == 0) return Results.BadRequest(new { error = "Empty image body" });
        if (req.ContentType?.Contains("png", StringComparison.OrdinalIgnoreCase) == true) fileName = slot + ".png";
        else if (req.ContentType?.Contains("webp", StringComparison.OrdinalIgnoreCase) == true) fileName = slot + ".webp";
    }

    return Results.Ok(s.SaveMedia(slot, bytes, fileName));
});

app.MapDelete("/api/media/{slot}", (string slot, HotelStore s) =>
{
    if (slot != "wallpaper" && slot != "logo") return Results.BadRequest(new { error = "Invalid slot" });
    return Results.Ok(s.DeleteMedia(slot));
});

// Rooms & Front Desk operations
app.MapGet("/api/rooms", (HotelStore s) => Results.Ok(s.GetRoomsSnapshot()));

app.MapPut("/api/rooms/{room}", (string room, RoomUpdateRequest req, HotelStore s) =>
    Results.Ok(s.UpdateRoom(room, req)));

app.MapPost("/api/rooms/{room}/message", (string room, SendMessageRequest req, HotelStore s) =>
{
    if (string.IsNullOrWhiteSpace(req.Body))
        return Results.BadRequest(new { error = "Message body is required" });
    return Results.Ok(s.SendRoomMessage(room, req));
});

app.MapPost("/api/rooms/{room}/dismiss-message", (string room, HotelStore s) =>
{
    s.DismissRoomMessage(room);
    return Results.Ok(new { ok = true });
});

app.MapPost("/api/rooms/{room}/checkout", (string room, HotelStore s) =>
    Results.Ok(s.CheckoutRoom(room)));

app.MapPost("/api/rooms/{room}/housekeeping", (string room, HousekeepingRequest req, HotelStore s) =>
    Results.Ok(s.SetHousekeepingStatus(room, req)));

app.MapPost("/api/rooms/{room}/command", (string room, RemoteCommand cmd, HotelStore s) =>
{
    s.QueueCommand(room, cmd.Type, cmd.Payload);
    return Results.Ok(new { ok = true });
});

// TV Client Endpoints
app.MapGet("/api/tv/config", (string? room, HotelStore s) =>
    Results.Ok(s.GetTvConfig(string.IsNullOrWhiteSpace(room) ? "204" : room)));

app.MapPost("/api/tv/heartbeat", (HeartbeatRequest req, HotelStore s) =>
    Results.Ok(s.RecordHeartbeat(req)));

// Scannable Wi-Fi QR Code PNG
app.MapGet("/api/wifi-qr.png", (string? ssid, string? pass, HotelStore s) =>
{
    var prop = s.GetProperty();
    var targetSsid = string.IsNullOrWhiteSpace(ssid) ? prop.WifiSsid : ssid;
    var targetPass = pass ?? prop.WifiPassword;
    var payload = QrPngGenerator.BuildWifiPayload(targetSsid, targetPass);
    var png = QrPngGenerator.RenderPng(payload, scale: 8, quietZone: 3);
    return Results.File(png, "image/png");
});

var initProp = store.GetProperty();
Console.WriteLine("HotelGTV.Server running on http://0.0.0.0:5080 (Front Desk UI: http://localhost:5080)");
Console.WriteLine($"Active Staff PIN ({(initProp.PinCustomized ? "custom" : "auto-generated — change in Web Console")}): {initProp.StaffPin}");
app.Run();
