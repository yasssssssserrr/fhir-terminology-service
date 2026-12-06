package de.ibourk.terminology;

import de.ibourk.terminology.load.TerminologyLoader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

/** Holds the current store. A reload builds a new store first and swaps it in; if loading fails, the old one stays. */
public class TerminologyRegistry {
    private final Path releaseDir;
    private final AtomicReference<TerminologyStore> current;

    public TerminologyRegistry(Path releaseDir) throws IOException {
        this.releaseDir = releaseDir;
        this.current = new AtomicReference<>(TerminologyLoader.load(releaseDir));
    }

    public TerminologyStore store() {
        return current.get();
    }

    public synchronized TerminologyStore reload() throws IOException {
        TerminologyStore fresh = TerminologyLoader.load(releaseDir);
        current.set(fresh);
        return fresh;
    }
}
