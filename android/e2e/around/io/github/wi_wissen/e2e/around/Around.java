package io.github.wi_wissen.e2e.around;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.net.InetSocketAddress;
import java.net.Socket;

/** For two_networks.py: an app of a pupil that tries to get around the internet block. It has only rights that every app gets. */
public class Around extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        String host = intent.getStringExtra("host");
        int port = intent.getIntExtra("port", 80);
        new Thread(() -> {
            StringBuilder said = new StringBuilder();
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            said.append("plain=").append(ask(new Socket(), host, port));
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities can = manager.getNetworkCapabilities(network);
                String name = can == null ? "gone" : can.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "vpn"
                    : can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi" : "mobile";
                said.append(' ').append(name).append(".process=");
                if (manager.bindProcessToNetwork(network)) {
                    said.append(ask(new Socket(), host, port));
                } else {
                    said.append("refused");
                }
                manager.bindProcessToNetwork(null);
                said.append(' ').append(name).append(".socket=");
                Socket socket = new Socket();
                try {
                    network.bindSocket(socket);
                    said.append(ask(socket, host, port));
                } catch (Exception e) {
                    said.append("refused");
                }
                said.append(' ').append(name).append(".factory=");
                try {
                    said.append(ask(network.getSocketFactory().createSocket(), host, port));
                } catch (Exception e) {
                    said.append("refused");
                }
            }
            pending.setResult(1, said.toString(), null);
            pending.finish();
        }).start();
    }

    private static String ask(Socket socket, String host, int port) {
        try (Socket open = socket) {
            open.connect(new InetSocketAddress(host, port), 1500);
            open.setSoTimeout(1500);
            open.getOutputStream().write("GET / HTTP/1.0\r\n\r\n".getBytes("US-ASCII"));
            return open.getInputStream().read() == 'H' ? "THROUGH" : "nothing";
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }
}
