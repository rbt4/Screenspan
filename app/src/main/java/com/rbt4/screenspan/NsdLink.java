package com.rbt4.screenspan;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class NsdLink {
    public static final String SERVICE_TYPE = "_screenspan._tcp.";
    public static final String SERVICE_NAME = "ScreenSpan-TV";
    private static final String TOKEN_ATTRIBUTE = "token";

    public static final class Endpoint {
        public final String baseUrl;
        public final String token;

        public Endpoint(String baseUrl, String token) {
            this.baseUrl = baseUrl;
            this.token = token;
        }
    }

    public interface Listener {
        void onEndpoint(Endpoint endpoint);
        void onStatus(String status);
    }

    private final NsdManager manager;
    private final Listener listener;
    private NsdManager.DiscoveryListener discoveryListener;
    private NsdManager.RegistrationListener registrationListener;
    private final AtomicBoolean resolving = new AtomicBoolean(false);

    public NsdLink(Context context, Listener listener) {
        this.manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        this.listener = listener;
    }

    public void advertise(int port, String token) {
        if (manager == null || registrationListener != null) return;
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(SERVICE_NAME);
        info.setServiceType(SERVICE_TYPE);
        info.setPort(port);
        info.setAttribute(TOKEN_ATTRIBUTE, token);
        registrationListener = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo serviceInfo) {
                listener.onStatus("TV visible to phone as " + serviceInfo.getServiceName());
            }
            @Override public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                listener.onStatus("TV discovery registration failed: " + errorCode);
            }
            @Override public void onServiceUnregistered(NsdServiceInfo serviceInfo) {}
            @Override public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {}
        };
        manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener);
    }

    public void discover() {
        if (manager == null || discoveryListener != null) return;
        discoveryListener = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String serviceType) {
                listener.onStatus("Looking for ScreenSpan TV…");
            }
            @Override public void onServiceFound(NsdServiceInfo serviceInfo) {
                if (!SERVICE_TYPE.equals(serviceInfo.getServiceType())) return;
                if (!resolving.compareAndSet(false, true)) return;
                manager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo info, int errorCode) {
                        resolving.set(false);
                        listener.onStatus("Found TV but could not resolve it: " + errorCode);
                    }
                    @Override public void onServiceResolved(NsdServiceInfo info) {
                        resolving.set(false);
                        InetAddress host = info.getHost();
                        if (host == null) {
                            listener.onStatus("TV discovery returned no address");
                            return;
                        }
                        Map<String, byte[]> attributes = info.getAttributes();
                        byte[] tokenBytes = attributes == null ? null : attributes.get(TOKEN_ATTRIBUTE);
                        if (tokenBytes == null || tokenBytes.length < 16) {
                            listener.onStatus("TV was found but its automatic pairing token was missing");
                            return;
                        }
                        String token = new String(tokenBytes, StandardCharsets.UTF_8);
                        listener.onEndpoint(new Endpoint(
                                "http://" + host.getHostAddress() + ":" + info.getPort(), token));
                    }
                });
            }
            @Override public void onServiceLost(NsdServiceInfo serviceInfo) {
                listener.onStatus("ScreenSpan TV disconnected");
            }
            @Override public void onDiscoveryStopped(String serviceType) {}
            @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                listener.onStatus("TV discovery failed: " + errorCode);
                stopDiscover();
            }
            @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) {}
        };
        manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
    }

    public void restartDiscovery() {
        stopDiscover();
        resolving.set(false);
        discover();
    }

    public void stopDiscover() {
        if (manager == null || discoveryListener == null) return;
        try { manager.stopServiceDiscovery(discoveryListener); } catch (Exception ignored) {}
        discoveryListener = null;
    }

    public void close() {
        stopDiscover();
        if (manager != null && registrationListener != null) {
            try { manager.unregisterService(registrationListener); } catch (Exception ignored) {}
            registrationListener = null;
        }
    }
}
