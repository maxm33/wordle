package src;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.MulticastSocket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;

public class NotificationReceiver extends Thread {
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final Queue<String> received;
    private final MulticastSocket socket;

    public NotificationReceiver(Queue<String> list, MulticastSocket socket) {
        this.received = list;
        this.socket = socket;
    }

    static String decode(DatagramPacket packet) {
        return new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8);
    }

    @Override
    public void run() {
        while (active.get()) {
            try {
                byte[] buf = new byte[256];
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                this.socket.receive(packet);
                this.received.add(decode(packet));
            } catch (SocketTimeoutException so) {
            } catch (IOException exception) {
                if (active.get()) {
                    System.err.println("Multicast notification receiver stopped: " + exception.getMessage());
                    active.set(false);
                }
            }
        }
    }

    public void stop_1() {
        active.set(false);
    }
}