package io.github.bsamsonov.listenreadfolder;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

/**
 * What the answer of a storage provider says about a folder. An error that may pass is not a missing folder: its place would go
 * to another book of the same name.
 */
public final class FolderAnswers {
    /** Asks the provider for the folder through one of the grants. */
    public interface Question { void ask(int grant) throws IOException; }

    private FolderAnswers() {}

    /** The provider says that the folder is not there; from another process its exception may arrive only as the text of another one. */
    public static boolean missing(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof BookFiles.MissingFolderException || cause instanceof FileNotFoundException
                    || String.valueOf(cause.getMessage()).contains("java.io.FileNotFoundException")) return true;
        }
        return false;
    }

    /**
     * Whether the folder is still there, as far as the grants of the app let it see. An unclear answer counts as yes: nothing moves.
     * @param grants the granted folders; null in place of one that cannot be read
     */
    public static boolean exists(LibraryCatalog.Identity folder, List<LibraryCatalog.Identity> grants, Question question) {
        for (int i = 0; i < grants.size(); i++) {
            LibraryCatalog.Identity grant = grants.get(i);
            if (grant == null || !folder.equals(grant) && !LibraryCatalog.inside(folder, grant)) continue;
            try {
                question.ask(i);
                return true;
            } catch (IOException | RuntimeException e) {
                // Only a folder inside the granted one is refused for being missing.
                boolean refused = e instanceof SecurityException && !folder.equals(grant);
                if (!refused && !missing(e)) return true;
            }
        }
        return false;
    }
}
