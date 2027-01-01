/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.extension

import app.morphe.util.namedRegisters
import app.morphe.util.names.origParameterTypes
import app.morphe.util.names.origRef
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val BOOL_TRUE = "Lorg/telegram/tgnet/TLRPC\$TL_boolTrue;"
internal const val BOOL_FALSE = "Lorg/telegram/tgnet/TLRPC\$TL_boolFalse;"
private const val BOOL = "Lorg/telegram/tgnet/TLRPC\$Bool;"

/** The two answers from 13.5 on, constants of one enum. */
internal val BOOL_CONSTANTS = mapOf(BOOL_TRUE to "$BOOL->boolTrue:$BOOL", BOOL_FALSE to "$BOOL->boolFalse:$BOOL")
private val COMPARED = listOf("Lorg/telegram/tgnet/TLEnum;", "Lorg/telegram/tgnet/TLObject;")

/**
 * A test of a server's answer: it starts at [start], reads the answer in register [answer] at [read]
 * and has its yes or no in register [result] from [end] on.
 */
internal class AnswerCheck(val start: Int, val read: Int, val end: Int, val answer: Int, val result: Int)

/**
 * The tests for [type], [BOOL_TRUE] or [BOOL_FALSE]: an `instance-of`, or from 13.5 a static call
 * handed the enum's constant and the answer.
 */
internal fun List<Instruction>.answerChecks(type: String): List<AnswerCheck> = indices.mapNotNull { at ->
    val registers = this[at].namedRegisters()
    when {
        this[at].opcode == Opcode.INSTANCE_OF && this[at].origRef() == type -> AnswerCheck(at, at, at, registers[1], registers[0])
        this[at].opcode == Opcode.SGET_OBJECT && this[at].origRef() == BOOL_CONSTANTS[type] -> comparison(at, registers.single())
        else -> null
    }
}

private fun List<Instruction>.comparison(at: Int, constant: Int): AnswerCheck? {
    val compare = getOrNull(at + 1)?.takeIf { it.opcode == Opcode.INVOKE_STATIC } ?: return null
    val call = (compare as ReferenceInstruction).reference as MethodReference
    val result = getOrNull(at + 2)?.takeIf { it.opcode == Opcode.MOVE_RESULT } ?: return null
    if (call.origParameterTypes != COMPARED || compare.namedRegisters()[0] != constant) return null

    return AnswerCheck(at, at + 1, at + 2, compare.namedRegisters()[1], result.namedRegisters().single())
}
