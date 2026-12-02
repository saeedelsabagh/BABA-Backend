package com.baba.backup;

import java.nio.file.Path;

@FunctionalInterface
public interface DumpExecutor {

    BackupResult create(Path output) throws Exception;

    default BackupResult execute(Path output) throws Exception {

        if (output == null) {
            throw new IllegalArgumentException(
                    "Backup output path must not be null"
            );
        }

        BackupResult result = create(output);

        if (result == null) {
            throw new IllegalStateException(
                    "DumpExecutor implementation returned null"
            );
        }

        return result;
    }
}
