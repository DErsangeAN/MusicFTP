package ro.sundean.musicftp;

import android.content.ContentResolver;
import android.net.Uri;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class FolderFtpServer {
    private final MusicFolder folder;
    private final InetAddress address;
    private final int port;
    private final String user;
    private final String password;
    private final ExecutorService clients = Executors.newCachedThreadPool();
    private final Set<Socket> clientSockets = new HashSet<>();
    private final Set<ServerSocket> passiveSockets = new HashSet<>();
    private volatile boolean running;
    private ServerSocket listener;

    FolderFtpServer(ContentResolver resolver, Uri treeUri, InetAddress address, int port,
                    String user, String password) throws IOException {
        this.user = user;
        this.password = password;
        folder = new MusicFolder(resolver, treeUri);
        MusicFolder.Entry root = folder.resolve("/");
        if (root == null || !root.directory) {
            throw new IOException("The selected folder is no longer available");
        }
        this.address = address;
        this.port = port;
    }

    void start() throws IOException {
        listener = new ServerSocket(port, 8, address);
        running = true;
        Thread acceptThread = new Thread(this::acceptLoop, "music-ftp-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    void stop() {
        running = false;
        closeQuietly(listener);
        synchronized (clientSockets) {
            for (Socket socket : clientSockets) closeQuietly(socket);
            clientSockets.clear();
        }
        synchronized (passiveSockets) {
            for (ServerSocket socket : passiveSockets) closeQuietly(socket);
            passiveSockets.clear();
        }
        clients.shutdownNow();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = listener.accept();
                socket.setSoTimeout(300_000);
                synchronized (clientSockets) {
                    clientSockets.add(socket);
                }
                clients.execute(() -> serve(socket));
            } catch (SocketException e) {
                if (running) stop();
            } catch (IOException e) {
                if (running) stop();
            }
        }
    }

    private void serve(Socket control) {
        ServerSocket dataServer = null;
        String cwd = "/";
        String givenUser = null;
        boolean loggedIn = false;
        try (Socket controlSocket = control;
             BufferedReader input = new BufferedReader(new InputStreamReader(
                     controlSocket.getInputStream(), StandardCharsets.UTF_8));
             BufferedWriter output = new BufferedWriter(new OutputStreamWriter(
                     controlSocket.getOutputStream(), StandardCharsets.UTF_8))) {
            reply(output, "220 Music FTP ready");
            String line;
            while (running && (line = input.readLine()) != null) {
                int split = line.indexOf(' ');
                String command = (split < 0 ? line : line.substring(0, split))
                        .toUpperCase(Locale.ROOT);
                String argument = split < 0 ? "" : line.substring(split + 1).trim();
                // Before login, only connection commands are allowed.
                if (!loggedIn && !command.equals("USER") && !command.equals("PASS")
                        && !command.equals("QUIT") && !command.equals("FEAT")
                        && !command.equals("SYST") && !command.equals("OPTS")) {
                    reply(output, "530 Login required");
                    continue;
                }
                switch (command) {
                    case "USER":
                        givenUser = argument;
                        loggedIn = false;
                        reply(output, "331 Enter password");
                        break;
                    case "PASS":
                        loggedIn = user.equals(givenUser) && password.equals(argument);
                        if (loggedIn) {
                            reply(output, "230 Logged in; read-only access");
                        } else {
                            try {
                                Thread.sleep(2000);
                            } catch (InterruptedException e) {
                                return;
                            }
                            reply(output, "530 Wrong user or password");
                        }
                        break;
                    case "SYST":
                        reply(output, "215 UNIX Type: L8");
                        break;
                    case "FEAT":
                        reply(output, "211-Features");
                        reply(output, " UTF8");
                        reply(output, " EPSV");
                        reply(output, " SIZE");
                        reply(output, " MDTM");
                        reply(output, "211 End");
                        break;
                    case "OPTS":
                        reply(output, "200 UTF8 enabled");
                        break;
                    case "TYPE":
                    case "MODE":
                    case "STRU":
                        reply(output, "200 Parameter accepted");
                        break;
                    case "NOOP":
                        reply(output, "200 OK");
                        break;
                    case "PWD":
                    case "XPWD":
                        reply(output, "257 \"" + cwd + "\"");
                        break;
                    case "CWD":
                    case "XCWD": {
                        String path = folder.normalize(cwd, unquote(argument));
                        MusicFolder.Entry entry = path == null ? null : folder.resolve(path);
                        if (entry != null && entry.directory) {
                            cwd = path;
                            reply(output, "250 Directory changed");
                        } else {
                            reply(output, "550 Directory unavailable");
                        }
                        break;
                    }
                    case "CDUP":
                    case "XCUP":
                        cwd = parent(cwd);
                        reply(output, "200 Directory changed");
                        break;
                    case "PASV":
                        closeQuietly(dataServer);
                        dataServer = createPassiveSocket();
                        reply(output, passiveAddress(dataServer.getLocalPort()));
                        break;
                    case "EPSV":
                        closeQuietly(dataServer);
                        dataServer = createPassiveSocket();
                        reply(output, "229 Entering Extended Passive Mode (|||"
                                + dataServer.getLocalPort() + "|)");
                        break;
                    case "LIST":
                    case "NLST":
                    case "MLSD": {
                        String requested = listingPath(argument);
                        String path = folder.normalize(cwd, requested);
                        MusicFolder.Entry entry = path == null ? null : folder.resolve(path);
                        if (entry == null) {
                            reply(output, "550 Path unavailable");
                            break;
                        }
                        if (dataServer == null) {
                            reply(output, "425 Use PASV or EPSV first");
                            break;
                        }
                        reply(output, "150 Sending list");
                        sendListing(dataServer, entry, command);
                        dataServer = null;
                        reply(output, "226 List sent");
                        break;
                    }
                    case "RETR": {
                        String path = folder.normalize(cwd, unquote(argument));
                        MusicFolder.Entry entry = path == null ? null : folder.resolve(path);
                        if (entry == null || entry.directory) {
                            reply(output, "550 File unavailable");
                            break;
                        }
                        if (dataServer == null) {
                            reply(output, "425 Use PASV or EPSV first");
                            break;
                        }
                        reply(output, "150 Sending file");
                        sendFile(dataServer, entry);
                        dataServer = null;
                        reply(output, "226 Transfer complete");
                        break;
                    }
                    case "SIZE": {
                        String path = folder.normalize(cwd, unquote(argument));
                        MusicFolder.Entry entry = path == null ? null : folder.resolve(path);
                        if (entry == null || entry.directory) {
                            reply(output, "550 File unavailable");
                        } else {
                            reply(output, "213 " + entry.size);
                        }
                        break;
                    }
                    case "MDTM": {
                        String path = folder.normalize(cwd, unquote(argument));
                        MusicFolder.Entry entry = path == null ? null : folder.resolve(path);
                        if (entry == null) {
                            reply(output, "550 File unavailable");
                        } else {
                            reply(output, "213 " + utcTimestamp(entry.modified));
                        }
                        break;
                    }
                    case "PORT":
                    case "EPRT":
                        reply(output, "502 Only passive mode is supported");
                        break;
                    case "STOR":
                    case "APPE":
                    case "DELE":
                    case "MKD":
                    case "XMKD":
                    case "RMD":
                    case "XRMD":
                    case "RNFR":
                    case "RNTO":
                        reply(output, "550 The server is read-only");
                        break;
                    case "QUIT":
                        reply(output, "221 Goodbye");
                        return;
                    default:
                        reply(output, "502 Unknown command");
                        break;
                }
            }
        } catch (IOException ignored) {
            // A client can disconnect during a listing or file transfer.
        } finally {
            closePassive(dataServer);
            synchronized (clientSockets) {
                clientSockets.remove(control);
            }
        }
    }

    private void sendListing(ServerSocket passive, MusicFolder.Entry entry, String mode)
            throws IOException {
        try (Socket data = acceptData(passive);
             BufferedWriter output = new BufferedWriter(new OutputStreamWriter(
                     data.getOutputStream(), StandardCharsets.UTF_8))) {
            List<MusicFolder.Entry> entries = entry.directory
                    ? folder.children(entry) : java.util.Collections.singletonList(entry);
            SimpleDateFormat date = new SimpleDateFormat("MMM dd HH:mm", Locale.US);
            for (MusicFolder.Entry child : entries) {
                if (child.name == null || child.name.contains("\r") || child.name.contains("\n")) {
                    continue;
                }
                if ("NLST".equals(mode)) {
                    output.write(child.name);
                } else if ("MLSD".equals(mode)) {
                    output.write((child.directory ? "type=dir;" : "type=file;")
                            + "size=" + child.size + ";modify="
                            + utcTimestamp(child.modified) + "; " + child.name);
                } else {
                    output.write((child.directory ? "drwxr-xr-x" : "-rw-r--r--")
                            + " 1 ftp ftp " + String.format(Locale.ROOT, "%10d", child.size)
                            + " " + date.format(new Date(child.modified)) + " " + child.name);
                }
                output.write("\r\n");
            }
            output.flush();
        } finally {
            closePassive(passive);
        }
    }

    private void sendFile(ServerSocket passive, MusicFolder.Entry entry) throws IOException {
        try (Socket data = acceptData(passive);
             InputStream input = folder.open(entry);
             OutputStream output = data.getOutputStream()) {
            byte[] buffer = new byte[32 * 1024];
            int count;
            while (running && (count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            output.flush();
        } finally {
            closePassive(passive);
        }
    }

    private ServerSocket createPassiveSocket() throws IOException {
        ServerSocket socket = new ServerSocket(0, 1, address);
        socket.setSoTimeout(20_000);
        synchronized (passiveSockets) {
            passiveSockets.add(socket);
        }
        return socket;
    }

    private String passiveAddress(int dataPort) {
        byte[] ip = address.getAddress();
        return "227 Entering Passive Mode (" + (ip[0] & 0xff) + ","
                + (ip[1] & 0xff) + "," + (ip[2] & 0xff) + ","
                + (ip[3] & 0xff) + "," + (dataPort / 256) + ","
                + (dataPort % 256) + ")";
    }

    private Socket acceptData(ServerSocket passive) throws IOException {
        if (passive == null) throw new SocketTimeoutException("FTP passive mode is missing");
        return passive.accept();
    }

    private void closePassive(ServerSocket passive) {
        if (passive == null) return;
        synchronized (passiveSockets) {
            passiveSockets.remove(passive);
        }
        closeQuietly(passive);
    }

    private static String listingPath(String argument) {
        String path = argument.trim();
        if (path.startsWith("-")) {
            int separator = path.indexOf(' ');
            return separator < 0 ? "" : path.substring(separator + 1).trim();
        }
        return path;
    }

    private static String parent(String path) {
        if (path == null || "/".equals(path)) return "/";
        int separator = path.lastIndexOf('/');
        return separator <= 0 ? "/" : path.substring(0, separator);
    }

    private static String unquote(String value) {
        String path = value.trim();
        if (path.length() >= 2 && path.startsWith("\"") && path.endsWith("\"")) {
            return path.substring(1, path.length() - 1);
        }
        return path;
    }

    private static String utcTimestamp(long millis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(millis));
    }

    private static void reply(BufferedWriter output, String message) throws IOException {
        output.write(message);
        output.write("\r\n");
        output.flush();
    }

    private static void closeQuietly(ServerSocket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
