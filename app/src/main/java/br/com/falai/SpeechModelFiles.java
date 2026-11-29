package br.com.falai;

import java.io.File;

/** Vosk supports both the older flat Portuguese model and newer am/ layouts. */
final class SpeechModelFiles {
    private SpeechModelFiles() { }
    static boolean installed(File folder) {
        return new File(folder, ".verified").isFile()
                && (new File(folder, "final.mdl").isFile() || new File(folder, "am/final.mdl").isFile());
    }
}
