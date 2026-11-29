package br.com.falai;

import java.io.File;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class SpeechModelFilesTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @Test public void portugueseFlatLayoutIsReadyWithoutDownloadingAgain() throws Exception {
        File model = temp.newFolder("vosk-model-small-pt-0.3");
        assertTrue(new File(model, "final.mdl").createNewFile());
        assertFalse(SpeechModelFiles.installed(model));
        assertTrue(new File(model, ".verified").createNewFile());
        assertTrue(SpeechModelFiles.installed(model));
    }
    @Test public void newerNestedLayoutStillRequiresVerifiedInstallation() throws Exception {
        File model = temp.newFolder("nested");
        assertTrue(new File(model, "am").mkdir());
        assertTrue(new File(model, "am/final.mdl").createNewFile());
        assertFalse(SpeechModelFiles.installed(model));
        assertTrue(new File(model, ".verified").createNewFile());
        assertTrue(SpeechModelFiles.installed(model));
    }
    @Test public void markerAloneDoesNotMakeIncompleteInstallationReady() throws Exception {
        File model = temp.newFolder("incomplete");
        assertTrue(new File(model, ".verified").createNewFile());
        assertFalse(SpeechModelFiles.installed(model));
    }
}
