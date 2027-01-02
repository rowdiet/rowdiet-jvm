package dev.rowdiet.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ShellTest {
    @Test
    void anOptionNamesAFolderAsTheUserWouldTypeIt() {
        Path here = Shell.folder();
        assertEquals("", Shell.option("-f", here));
        assertEquals("-f services/app ", Shell.option("-f", here.resolve("services").resolve("app")));
        assertEquals("-f " + here.getParent() + " ", Shell.option("-f", here.getParent()));
    }
}
