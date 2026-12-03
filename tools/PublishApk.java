package de.teladi.btmaus.build;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

final class PublishApk {
    public static void main(String[] args) {
        try {
            Files.move(Paths.get(args[0]), Paths.get(args[1]), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) {
            System.err.println("APK konnte nicht am Zielpfad abgelegt werden: " + failure.getMessage());
            System.exit(1);
        }
    }
}
