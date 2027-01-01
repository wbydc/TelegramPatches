/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.util.names

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val ARRAY_LIST = "Ljava/util/ArrayList;"
private const val PLAIN_CONSTRUCTOR = "<init>()V"
private const val SELECTOR_CONSTRUCTOR = "<init>(B)V"

/**
 * The constructor the extension's `HostNames.newApi` makes the API class [source] with: the one
 * without arguments, put back where the build dropped it, or, for a class merged with others, the
 * one that takes the class's selector.
 */
internal fun BytecodePatchContext.apiConstructor(source: String): String {
    if (TelegramNames.of(this).selector(source) != null) return SELECTOR_CONSTRUCTOR
    restoreApiConstructor(source)

    return PLAIN_CONSTRUCTOR
}

/**
 * Makes sure the API class [source] has its no-argument constructor in this build. 13.5's R8 builds
 * most of these objects where they're used and drops the constructor, which the extension calls by
 * reflection and the patches' own code calls directly. The one put back starts each list empty.
 *
 * shortcut: any other default is lost; read the class's constructor in an older build before the
 * extension makes a new kind of object.
 */
internal fun BytecodePatchContext.restoreApiConstructor(source: String): Boolean {
    val names = TelegramNames.of(this)
    val type = names.type(source)
    if (names.isIdentity || !names.origType(type).startsWith(TelegramNames.API_PACKAGE)) return false
    if (names.selector(names.origType(type)) != null) return false

    return restoreConstructor(type)
}

@Suppress("DEPRECATION")
private fun BytecodePatchContext.restoreConstructor(type: String): Boolean {
    val owner = classDefByOrNull(type) ?: return false
    if (owner.hasPlainConstructor()) return true
    // An interface has none, and an enum's takes its constant's name and number.
    if (AccessFlags.INTERFACE.isSet(owner.accessFlags) || AccessFlags.ENUM.isSet(owner.accessFlags)) return false
    val parent = owner.superclass ?: return false
    // Past the app's own classes there's only Object.
    if (classDefByOrNull(parent) != null && !restoreConstructor(parent)) return false

    val lists = owner.instanceFields.filter { it.type == ARRAY_LIST }
    val constructor = ImmutableMethod(
        type, "<init>", emptyList(), "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, null, null,
        MutableMethodImplementation(2),
    ).toMutable()
    constructor.addInstructions(
        0,
        "invoke-direct { p0 }, $parent-><init>()V\n" +
            lists.joinToString("") {
                """
                new-instance v0, $ARRAY_LIST
                invoke-direct { v0 }, $ARRAY_LIST-><init>()V
                iput-object v0, p0, $type->${it.name}:$ARRAY_LIST
                """.trimIndent() + "\n"
            } + "return-void",
    )
    mutableClassDefBy(owner).methods.add(constructor)

    return true
}

/**
 * Lets a stub write the flags of the API class [source]. 13.5's Telegram sets the flags of its
 * optional parts as it sends a request and keeps the field private; the other bits are still the caller's.
 */
internal fun BytecodePatchContext.openApiFlags(source: String) {
    if (!source.startsWith(TelegramNames.API_PACKAGE)) return
    val flags = tgMutableClassDefByOrNull(source)?.fields?.singleOrNull { it.name == "flags" && it.type == "I" } ?: return
    flags.accessFlags = flags.accessFlags and AccessFlags.PRIVATE.value.inv() or AccessFlags.PUBLIC.value
}

private fun ClassDef.hasPlainConstructor() = methods.any { it.name == "<init>" && it.parameterTypes.isEmpty() }

/** Smali that makes the API class [source] in [into]. One merged with others takes its selector, which goes through [spare]. */
internal fun BytecodePatchContext.makesApi(source: String, into: String, spare: String): String {
    val selector = TelegramNames.of(this).selector(source)
        ?: return "new-instance $into, $source\ninvoke-direct { $into }, $source->$PLAIN_CONSTRUCTOR"

    return "new-instance $into, $source\nconst/16 $spare, $selector\ninvoke-direct { $into, $spare }, $source->$SELECTOR_CONSTRUCTOR"
}
