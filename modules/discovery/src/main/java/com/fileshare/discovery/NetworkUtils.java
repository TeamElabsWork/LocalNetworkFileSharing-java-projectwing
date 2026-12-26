package com.fileshare.discovery;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class NetworkUtils {
    private static final InetAddress LIMITED_BROADCAST = address("255.255.255.255");

    private NetworkUtils() {}

    public static List<InetAddress> localIpv4Addresses() {
        Set<InetAddress> addresses = new LinkedHashSet<>();
        for (NetworkInterface networkInterface : interfaces()) {
            try {
                if (!networkInterface.isUp() || networkInterface.isLoopback() || networkInterface.isVirtual()
                        || networkInterface.isPointToPoint()) {
                    continue;
                }
                Enumeration<InetAddress> candidates = networkInterface.getInetAddresses();
                while (candidates.hasMoreElements()) {
                    InetAddress candidate = candidates.nextElement();
                    if (candidate instanceof Inet4Address && !candidate.isLoopbackAddress()) {
                        addresses.add(candidate);
                    }
                }
            } catch (SocketException ignored) {
            }
        }
        return List.copyOf(addresses);
    }

    public static List<InetAddress> broadcastAddresses() {
        Set<InetAddress> addresses = new LinkedHashSet<>();
        for (NetworkInterface networkInterface : interfaces()) {
            try {
                if (!networkInterface.isUp() || networkInterface.isLoopback() || networkInterface.isVirtual()
                        || networkInterface.isPointToPoint()) {
                    continue;
                }
                for (InterfaceAddress interfaceAddress : networkInterface.getInterfaceAddresses()) {
                    InetAddress broadcast = interfaceAddress.getBroadcast();
                    if (broadcast instanceof Inet4Address) {
                        addresses.add(broadcast);
                    }
                }
            } catch (SocketException ignored) {
            }
        }
        if (addresses.isEmpty()) {
            addresses.add(LIMITED_BROADCAST);
        }
        return List.copyOf(addresses);
    }

    private static List<NetworkInterface> interfaces() {
        List<NetworkInterface> result = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> networkInterfaces = NetworkInterface.getNetworkInterfaces();
            if (networkInterfaces != null) {
                while (networkInterfaces.hasMoreElements()) {
                    result.add(networkInterfaces.nextElement());
                }
            }
        } catch (SocketException ignored) {
        }
        return result;
    }

    private static InetAddress address(String value) {
        try {
            return InetAddress.getByName(value);
        } catch (java.net.UnknownHostException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
