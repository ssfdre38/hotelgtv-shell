using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;

namespace HotelGTV.Server;

/// <summary>
/// Responds to LAN UDP broadcast discovery packets on port 5081 so any Google TV / Android TV
/// running HotelGTV can automatically locate the property server without manual IP entry or ADB.
/// </summary>
public sealed class LanDiscoveryService : BackgroundService
{
    public const int DiscoveryPort = 5081;
    private readonly HotelStore _store;
    private readonly int _httpPort;

    public LanDiscoveryService(HotelStore store, int httpPort = 5080)
    {
        _store = store;
        _httpPort = httpPort;
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        UdpClient? udp = null;
        try
        {
            udp = new UdpClient();
            udp.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            udp.Client.Bind(new IPEndPoint(IPAddress.Any, DiscoveryPort));
            Console.WriteLine($"HotelGTV LAN Discovery responder listening on UDP :{DiscoveryPort}");

            while (!stoppingToken.IsCancellationRequested)
            {
                var result = await udp.ReceiveAsync(stoppingToken);
                var msg = Encoding.UTF8.GetString(result.Buffer).Trim();
                if (!msg.StartsWith("HOTELGTV_DISCOVER", StringComparison.OrdinalIgnoreCase))
                    continue;

                var lanIp = ResolveBestLanIp(result.RemoteEndPoint.Address);
                var prop = _store.GetProperty();
                var payload = JsonSerializer.Serialize(new
                {
                    service = "HotelGTV.Server",
                    serverUrl = $"http://{lanIp}:{_httpPort}",
                    hotelName = prop.HotelName,
                    port = _httpPort
                });
                var bytes = Encoding.UTF8.GetBytes(payload);
                await udp.SendAsync(bytes, bytes.Length, result.RemoteEndPoint);
            }
        }
        catch (OperationCanceledException)
        {
        }
        catch (Exception ex)
        {
            Console.WriteLine($"LAN Discovery warning: {ex.Message}");
        }
        finally
        {
            udp?.Dispose();
        }
    }

    private static string ResolveBestLanIp(IPAddress requester)
    {
        try
        {
            var reqBytes = requester.GetAddressBytes();
            string? rfc1918Fallback = null;
            string? anyFallback = null;

            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Tunnel) continue;

                foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                {
                    if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                    var ip = ua.Address;
                    if (IPAddress.IsLoopback(ip)) continue;

                    var b = ip.GetAddressBytes();
                    if (b[0] == 169 && b[1] == 254) continue; // skip APIPA link-local

                    // Exact /24 subnet match with requesting TV always wins
                    if (reqBytes.Length == 4 && b[0] == reqBytes[0] && b[1] == reqBytes[1] && b[2] == reqBytes[2])
                    {
                        return ip.ToString();
                    }

                    bool isRfc1918 = (b[0] == 192 && b[1] == 168)
                                  || (b[0] == 10)
                                  || (b[0] == 172 && b[1] >= 16 && b[1] <= 31);
                    if (isRfc1918 && rfc1918Fallback == null) rfc1918Fallback = ip.ToString();
                    anyFallback ??= ip.ToString();
                }
            }
            if (rfc1918Fallback != null) return rfc1918Fallback;
            if (anyFallback != null) return anyFallback;
        }
        catch
        {
        }
        return "127.0.0.1";
    }
}
