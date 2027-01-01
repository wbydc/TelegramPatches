/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import java.util.ArrayList;
import java.util.List;

/** Message numbers as 13.5's requests for messages take them: an InputMessage each, where older builds took the numbers. */
final class InputMessages {
    private InputMessages() {}

    static ArrayList<Object> of(ClassLoader loader, List<Integer> ids) throws ReflectiveOperationException {
        ArrayList<Object> inputs = new ArrayList<>();
        for (int id : ids) {
            Object input = HostNames.newApi(loader, "TL_inputMessageID");
            input.getClass().getField("id").setInt(input, id);
            inputs.add(input);
        }

        return inputs;
    }
}
