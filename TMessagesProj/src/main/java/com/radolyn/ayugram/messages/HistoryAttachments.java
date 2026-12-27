package com.radolyn.ayugram.messages;

import com.radolyn.ayugram.database.dao.DeletedMessageDao;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;

/** Paths may come from an imported database and the same file may belong to several accounts. */
final class HistoryAttachments {
    private HistoryAttachments() {}

    static void removeUnused(DeletedMessageDao dao, Collection<String> candidates, File... roots) {
        HashSet<String> unique = new HashSet<>(candidates);
        unique.remove(null);
        unique.remove("");
        ArrayList<String> files = new ArrayList<>(unique);
        // Each candidate is bound four times in the UNION. Stay under the older SQLite variable limit.
        for (int start = 0; start < files.size(); start += 200) {
            List<String> batch = files.subList(start, Math.min(start + 200, files.size()));
            unique.removeAll(dao.referencedMediaPaths(batch));
        }
        for (String path : unique) {
            File file = new File(path);
            if (!file.isAbsolute() || file.getName().startsWith(".")) continue;
            for (File root : roots) {
                if (!root.equals(file.getParentFile())) continue;
                try {
                    // Delete only a direct, regular file of the expected directory.
                    if (file.isFile() && file.getCanonicalFile().equals(new File(root.getCanonicalFile(), file.getName()))) {
                        file.delete();
                    }
                } catch (IOException | SecurityException ignored) {
                    // Leave inaccessible media intact.
                }
                break;
            }
        }
    }
}
