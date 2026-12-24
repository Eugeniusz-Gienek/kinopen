/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.eugeniusz_gienek.kinopen.network;

import androidx.annotation.NonNull;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.mserref.NtStatus;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.msfscc.fileinformation.FileStandardInformation;
import com.hierynomus.mssmb2.SMB2CreateDisposition;
import com.hierynomus.mssmb2.SMB2ShareAccess;
import com.hierynomus.mssmb2.SMBApiException;
import com.hierynomus.protocol.commons.EnumWithValue;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;
import com.hierynomus.smbj.share.Share;
import com.rapid7.client.dcerpc.mssrvs.ServerService;
import com.rapid7.client.dcerpc.mssrvs.dto.NetShareInfo1;
import com.rapid7.client.dcerpc.transport.SMBTransportFactories;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The shares of Windows, Samba and most network drives. The first part of a path is the share */
final class Smb extends Connection {
    private static final int DISK = 0;

    private final SMBClient client;
    private final com.hierynomus.smbj.connection.Connection connection;
    private final Session session;
    private final String base;
    private final Map<String, DiskShare> shares = new HashMap<>();

    Smb(Server s) throws IOException {
        base = Server.join(s.folder, "");
        client = new SMBClient(SmbConfig.builder().withTimeout(PATIENCE_MS, TimeUnit.MILLISECONDS).withSoTimeout(PATIENCE_MS * 2)
                                       .withReadBufferSize(1 << 20).withDfsEnabled(true).build());
        try {
            connection = client.connect(s.address, s.realPort());
            session = login(s);
        } catch (IOException | RuntimeException e) {
            client.close();
            throw why(e);
        }
    }

    private Session login(Server s) {
        if (s.user.isEmpty()) try {
            return connection.authenticate(AuthenticationContext.guest());
        } catch (RuntimeException e) {
            return connection.authenticate(AuthenticationContext.anonymous());
        }
        int at = s.user.indexOf('\\');
        return connection.authenticate(new AuthenticationContext(s.user.substring(at + 1), s.password.toCharArray(), at < 0 ? "" : s.user.substring(0, at)));
    }

    static Problem why(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (!(c instanceof SMBApiException)) continue;
            NtStatus status = ((SMBApiException) c).getStatus();
            String says = String.valueOf(status);
            if (status == NtStatus.STATUS_LOGON_FAILURE || says.contains("PASSWORD") || says.contains("ACCOUNT") || says.contains("LOGON"))
                return new Problem(Problem.What.LOGIN, says, e);
            if (status == NtStatus.STATUS_ACCESS_DENIED) return new Problem(Problem.What.DENIED, says, e);
            if (status == NtStatus.STATUS_BAD_NETWORK_NAME || says.contains("NOT_FOUND") || says.contains("NO_SUCH_FILE"))
                return new Problem(Problem.What.GONE, says, e);
            return new Problem(Problem.What.OTHER, says, e);
        }
        return Problem.of(e);
    }

    private synchronized DiskShare share(String name) throws IOException {
        DiskShare d = shares.get(name);
        if (d != null && d.isConnected()) return d;
        Share s = session.connectShare(name);
        if (!(s instanceof DiskShare)) throw new Problem(Problem.What.GONE, name);
        shares.put(name, d = (DiskShare) s);
        return d;
    }

    private String full(String path) {
        return path.startsWith("/") ? Server.join(path, "") : Server.join(base, path);
    }

    @NonNull
    @Override
    String place(String path) {
        return "/" + full(path);
    }

    @Override
    List<Entry> list(String path) throws IOException {
        String full = full(path);
        List<Entry> all = new ArrayList<>();
        if (full.isEmpty()) {
            List<NetShareInfo1> found;
            try {
                found = new ServerService(SMBTransportFactories.SRVSVC.getTransport(session)).getShares1();
            } catch (IOException | RuntimeException e) {
                // Many servers don't tell guests. With its name one gets there all the same
                throw connection.isConnected() ? new Problem(Problem.What.NO_SHARES, e.getMessage(), e) : why(e);
            }
            for (NetShareInfo1 s : found)
                if ((s.getType() & 0xffff) == DISK && !s.getNetName().endsWith("$")) all.add(new Entry(s.getNetName(), true, 0, 0));
            return all;
        }
        int at = full.indexOf('/');
        try {
            for (FileIdBothDirectoryInformation f : share(at < 0 ? full : full.substring(0, at)).list(at < 0 ? "" : full.substring(at + 1).replace('/', '\\'))) {
                if (hidden(f.getFileName()) || EnumWithValue.EnumUtils.isSet(f.getFileAttributes(), FileAttributes.FILE_ATTRIBUTE_HIDDEN)) continue;
                all.add(new Entry(f.getFileName(), EnumWithValue.EnumUtils.isSet(f.getFileAttributes(), FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
                                  f.getEndOfFile(), f.getLastWriteTime().toEpochMillis() / 1000));
            }
        } catch (RuntimeException e) {
            throw why(e);
        }
        return all;
    }

    @Override
    Source open(String path) throws IOException {
        String full = full(path);
        int at = full.indexOf('/');
        if (at < 0) throw new Problem(Problem.What.GONE, full);
        try {
            File f = share(full.substring(0, at)).openFile(full.substring(at + 1).replace('/', '\\'), EnumSet.of(AccessMask.GENERIC_READ), null,
                                                           SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null);
            long size = f.getFileInformation(FileStandardInformation.class).getEndOfFile();
            return new Source() {
                @Override
                public long size() {
                    return size;
                }

                @Override
                public int read(long from, byte[] into, int offset, int length) throws IOException {
                    try {
                        return from >= size ? -1 : f.read(into, from, offset, length);
                    } catch (RuntimeException e) {
                        throw why(e);
                    }
                }

                @Override
                public void close() {
                    f.closeSilently();
                }
            };
        } catch (RuntimeException e) {
            throw why(e);
        }
    }

    @Override
    boolean alive() {
        return connection.isConnected();
    }

    @Override
    void probe() throws IOException {
        DiskShare any;
        synchronized (this) {
            any = shares.isEmpty() ? null : shares.values().iterator().next();
        }
        // The one for the names of the shares can't be asked again
        if (any == null) throw new Problem(Problem.What.REACH, "Not known");
        try {
            any.folderExists("");
        } catch (RuntimeException e) {
            throw why(e);
        }
    }

    @Override
    void close() {
        try {
            // Without saying goodbye: a server that's gone doesn't answer to that, either
            connection.close(true);
        } catch (IOException | RuntimeException ignored) {
            // Then it is closed
        }
        client.close();
    }
}
