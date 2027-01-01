/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe

import app.morphe.util.names.apiConstructor
import app.morphe.util.names.origDescriptor
import app.morphe.util.names.origName
import app.morphe.util.names.tgClassDefByOrNull
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import java.io.File

/**
 * Those of the API classes [types] the extension couldn't make one of on [build], once the patches
 * put back the constructors R8 dropped.
 */
internal fun FixtureDex.unmakeable(build: File, types: Collection<String>): List<String> {
    val context = PatchContexts.of(withParents(build, types.toSet()))

    return types.filter { type ->
        val constructor = context.apiConstructor(type)
        context.tgClassDefByOrNull(type)?.methods?.any {
            "${it.origName}${it.origDescriptor}" == constructor && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    }
}

/** [types] of [build] and every class of the app's they extend. */
internal fun FixtureDex.withParents(build: File, types: Set<String>): List<ClassDef> {
    val found = LinkedHashMap<String, ClassDef>()
    var wanted = types
    while (wanted.isNotEmpty()) {
        val read = classes(build, wanted).values
        read.associateByTo(found) { it.type }
        wanted = read.mapNotNull { it.superclass }.filter { it !in found && !it.startsWith("Ljava/") && !it.startsWith("Landroid/") }.toSet()
    }

    return found.values.toList()
}
