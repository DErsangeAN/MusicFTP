package ro.sundean.musicftp;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

final class MusicFolder {
    static final class Entry {
        final Uri uri;
        final String name;
        final boolean directory;
        final long size;
        final long modified;

        Entry(Uri uri, String name, boolean directory, long size, long modified) {
            this.uri = uri;
            this.name = name;
            this.directory = directory;
            this.size = size;
            this.modified = modified;
        }
    }

    private final ContentResolver resolver;
    private final Uri treeUri;
    private final String rootDocumentId;

    MusicFolder(ContentResolver resolver, Uri treeUri) throws IOException {
        this.resolver = resolver;
        this.treeUri = treeUri;
        try {
            rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (IllegalArgumentException e) {
            throw new IOException("The selected folder is no longer available", e);
        }
        if (rootDocumentId == null) {
            throw new IOException("The selected folder is no longer available");
        }
    }

    String normalize(String currentDirectory, String requested) {
        String path = requested == null ? "" : requested.trim().replace('\\', '/');
        List<String> parts = new ArrayList<>();
        if (!path.startsWith("/") && currentDirectory != null) {
            addParts(parts, currentDirectory);
        }
        if (!path.isEmpty()) {
            for (String part : path.split("/")) {
                if (part.isEmpty() || ".".equals(part)) continue;
                if ("..".equals(part)) {
                    if (parts.isEmpty()) return null;
                    parts.remove(parts.size() - 1);
                } else {
                    parts.add(part);
                }
            }
        }
        return parts.isEmpty() ? "/" : "/" + join(parts);
    }

    Entry resolve(String normalizedPath) throws IOException {
        String path = normalizedPath == null ? "/" : normalizedPath;
        Entry current = queryEntry(
                DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocumentId));
        if (current == null || !current.directory) return null;

        if ("/".equals(path)) return current;
        String[] parts = path.substring(1).split("/");
        for (String part : parts) {
            Entry match = null;
            for (Entry child : children(current)) {
                if (part.equals(child.name)) {
                    match = child;
                    break;
                }
            }
            if (match == null) return null;
            current = match;
        }
        return current;
    }

    List<Entry> children(Entry directory) throws IOException {
        if (directory == null || !directory.directory) return new ArrayList<>();
        String documentId = DocumentsContract.getDocumentId(directory.uri);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId);
        return queryChildren(childrenUri);
    }

    InputStream open(Entry entry) throws IOException {
        if (entry == null || entry.directory) throw new IOException("Not a file");
        try {
            InputStream input = resolver.openInputStream(entry.uri);
            if (input == null) throw new IOException("The file cannot be read");
            return input;
        } catch (SecurityException e) {
            throw new IOException("Android revoked access to the chosen folder", e);
        }
    }

    private List<Entry> queryChildren(Uri childrenUri) throws IOException {
        List<Entry> result = new ArrayList<>();
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
        };
        try (Cursor cursor = resolver.query(childrenUri, projection, null, null, null)) {
            if (cursor == null) throw new IOException("Cannot read the folder contents");
            int idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            int sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
            int modifiedIndex =
                    cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
            while (cursor.moveToNext()) {
                String id = cursor.getString(idIndex);
                String name = cursor.getString(nameIndex);
                String mime = cursor.getString(mimeIndex);
                long size = sizeIndex < 0 || cursor.isNull(sizeIndex)
                        ? 0 : cursor.getLong(sizeIndex);
                long modified = modifiedIndex < 0 || cursor.isNull(modifiedIndex)
                        ? 0 : cursor.getLong(modifiedIndex);
                Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id);
                result.add(new Entry(documentUri, name,
                        DocumentsContract.Document.MIME_TYPE_DIR.equals(mime), size, modified));
            }
        } catch (SecurityException e) {
            throw new IOException("Android revoked access to the chosen folder", e);
        }
        return result;
    }

    private Entry queryEntry(Uri documentUri) throws IOException {
        String[] projection = {
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
        };
        try (Cursor cursor = resolver.query(documentUri, projection, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            String name = cursor.getString(cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME));
            String mime = cursor.getString(cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_MIME_TYPE));
            int sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
            int modifiedIndex =
                    cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
            long size = sizeIndex < 0 || cursor.isNull(sizeIndex)
                    ? 0 : cursor.getLong(sizeIndex);
            long modified = modifiedIndex < 0 || cursor.isNull(modifiedIndex)
                    ? 0 : cursor.getLong(modifiedIndex);
            return new Entry(documentUri, name,
                    DocumentsContract.Document.MIME_TYPE_DIR.equals(mime), size, modified);
        } catch (SecurityException e) {
            throw new IOException("Android revoked access to the chosen folder", e);
        }
    }

    private static void addParts(List<String> target, String path) {
        for (String part : path.split("/")) {
            if (!part.isEmpty() && !".".equals(part)) target.add(part);
        }
    }

    private static String join(List<String> parts) {
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (builder.length() > 0) builder.append('/');
            builder.append(part);
        }
        return builder.toString();
    }
}
