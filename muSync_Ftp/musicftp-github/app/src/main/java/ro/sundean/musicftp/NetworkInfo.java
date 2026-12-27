package ro.sundean.musicftp;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;

import java.net.Inet4Address;
import java.net.InetAddress;

/** Reads the Wi-Fi network details without needing Location/GPS. */
final class NetworkInfo {
    private NetworkInfo() {}

    private static LinkProperties wifi(Context context) {
        ConnectivityManager manager = (ConnectivityManager)
                context.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return manager.getLinkProperties(network);
            }
        }
        return null;
    }

    /** Router address and subnet size, for example 192.168.1.1/24. */
    static String currentNetworkId(Context context) {
        LinkProperties link = wifi(context);
        if (link == null) return null;
        String gateway = null;
        for (RouteInfo route : link.getRoutes()) {
            if (route.isDefaultRoute() && route.getGateway() instanceof Inet4Address) {
                gateway = route.getGateway().getHostAddress();
            }
        }
        for (LinkAddress address : link.getLinkAddresses()) {
            if (gateway != null && address.getAddress() instanceof Inet4Address) {
                return gateway + "/" + address.getPrefixLength();
            }
        }
        return null;
    }

    static InetAddress currentIpv4(Context context) {
        LinkProperties link = wifi(context);
        if (link == null) return null;
        for (LinkAddress address : link.getLinkAddresses()) {
            if (address.getAddress() instanceof Inet4Address) return address.getAddress();
        }
        return null;
    }
}
