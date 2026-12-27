package io.github.wi_wissen.e2e.around;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * For two_networks.py: an app of a pupil that tries to get around the internet block, with TCP and UDP (as browsers
 * use it), over IPv4 and IPv6. It has only rights that every app gets.
 */
public class Around extends BroadcastReceiver {
    private static final int WAIT = 1500;
    private final StringBuilder said = new StringBuilder();
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private String[] hosts;
    private int port;

    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pending = goAsync();
        hosts = intent.getStringExtra("hosts").split(",");
        port = intent.getIntExtra("port", 80);
        new Thread(() -> {
            try {
                ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
                tryAll("plain", null);
                for (Network network : manager.getAllNetworks()) {
                    NetworkCapabilities can = manager.getNetworkCapabilities(network);
                    String name = can == null ? "gone" : can.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "vpn"
                        : can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi" : "mobile";
                    if (manager.bindProcessToNetwork(network)) {
                        tryAll(name + ".process", null);
                    } else {
                        said.append(name).append(".process=refused ");
                    }
                    manager.bindProcessToNetwork(null);
                    tryAll(name + ".socket", network);
                }
            } catch (Exception e) {
                said.append("failed=").append(e.getClass().getSimpleName());
            }
            pending.setResult(1, said.toString().trim(), null);
            pending.finish();
        }).start();
    }

    /** Every host with TCP and UDP at once. [network]: the sockets are tied to it. */
    private void tryAll(String how, Network network) throws Exception {
        List<String> names = new ArrayList<>();
        List<Future<String>> answers = new ArrayList<>();
        for (String host : hosts) {
            String version = host.contains(":") ? "6" : "4";
            names.add(how + ".tcp" + version);
            answers.add(threads.submit(() -> tcp(network, host)));
            names.add(how + ".udp" + version);
            answers.add(threads.submit(() -> udp(network, host)));
        }
        for (int i = 0; i < names.size(); i++) {
            said.append(names.get(i)).append('=').append(answers.get(i).get()).append(' ');
        }
    }

    private String tcp(Network network, String host) {
        try (Socket socket = new Socket()) {
            if (network != null) {
                network.bindSocket(socket);
            }
            socket.connect(new InetSocketAddress(host, port), WAIT);
            socket.setSoTimeout(WAIT);
            socket.getOutputStream().write("GET / HTTP/1.0\r\n\r\n".getBytes("US-ASCII"));
            return socket.getInputStream().read() == 'H' ? "THROUGH" : "nothing";
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }

    private String udp(Network network, String host) {
        try (DatagramSocket socket = new DatagramSocket()) {
            if (network != null) {
                network.bindSocket(socket);
            }
            socket.setSoTimeout(WAIT);
            socket.send(new DatagramPacket(new byte[] {'?'}, 1, new InetSocketAddress(host, port)));
            DatagramPacket answer = new DatagramPacket(new byte[8], 8);
            socket.receive(answer);
            return answer.getData()[0] == 'H' ? "THROUGH" : "nothing";
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }
}
