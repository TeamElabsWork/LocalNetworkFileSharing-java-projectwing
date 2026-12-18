package com.fileshare.ui.fx;

import com.fileshare.contracts.port.UiServices;
import javafx.application.Application;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;

/**
 * Starts the JavaFX UI with the given services. JavaFX instantiates the Application class itself, so the services
 * are handed over through a static field set right before {@code Application.launch}.
 */
public final class FxLauncher {
    private static volatile UiServices services;
    private static volatile Throwable startupError;
    private static volatile String localIpAddress = "Unavailable";

    private FxLauncher() {}

    /** Blocks until the window is closed. */
    public static void launch(UiServices uiServices, String... args) {
        services = uiServices;
        startupError = null;
        localIpAddress = findLocalIpAddress();
        Application.launch(FileShareFxApp.class, args);
    }

    public static void showStartupError(Throwable error) {
        services = null;
        startupError = error;
        Application.launch(FileShareFxApp.class);
    }

    static UiServices services() {
        return services;
    }

    static Throwable startupError() {
        return startupError;
    }

    static String localIpAddress() {
        return localIpAddress;
    }

    private static String findLocalIpAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface networkInterface = interfaces.nextElement();
                if (!networkInterface.isUp() || networkInterface.isLoopback() || networkInterface.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = networkInterface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (SocketException ignored) {
        }
        return "Unavailable";
    }
}
