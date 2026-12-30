/*
 * Original code credited to Hoo-dles (https://codeberg.org/hoodles/morphe-patches), GPLv3.
 *
 * Updated for Google News 5.172.0.1046319940.
 */

package com.hfbauman.patches.googlenews

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.hfbauman.patches.googlenews.GoogleNewsConstants.COMPATIBILITY_GOOGLE_NEWS

private fun constOneInstruction(reg: Int): String =
    if (reg < 16) "const/4 v$reg, 0x1" else "const/16 v$reg, 0x1"

@Suppress("unused")
val googleNewsEnableCustomTabsPatch = bytecodePatch(
    name = "Enable custom tabs",
    description = "Opens articles in your default browser using Custom Tabs.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_NEWS)

    execute {
        // 1. Force ArticleCustomTabs__use_supported_custom_tabs = true.
        IsExperimentEnabledFingerprint.method.addInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )

        // 2. Force ArticleCustomTabs__use_open_in_browser_fallback = true.
        UseOpenInBrowserFallbackFingerprint.method.addInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )

        // 3. Bypass the supported-browsers allowlist check in adxq.a().
        IsSupportedBrowserFingerprint.let { match ->
            val resultIndex = match.instructionMatches.last().index
            val resultReg = match.method.getInstruction<OneRegisterInstruction>(resultIndex).registerA
            match.method.addInstruction(resultIndex + 1, constOneInstruction(resultReg))
        }

        // 4. Force the Custom Tabs enabled boolean field on the manager class (adxb.h) to true
        //    inside its Dagger factory method (adxc.a()).
        val managerType = CustomTabsBindServiceFingerprint.classDef.type
        var patchedFactory = false

        classDefForEach { classDef ->
            if (patchedFactory || classDef.type == managerType) return@classDefForEach
            for (method in classDef.methods) {
                val instructions = method.implementation?.instructions?.toList() ?: continue
                val createsManager = instructions.any { insn ->
                    insn.opcode == Opcode.NEW_INSTANCE &&
                        ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type == managerType
                }
                if (!createsManager) continue

                val fieldWriteIndex = instructions.indexOfFirst { insn ->
                    insn.opcode == Opcode.IPUT_BOOLEAN &&
                        ((insn as? ReferenceInstruction)?.reference as? FieldReference)
                            ?.let { it.definingClass == managerType && it.type == "Z" } == true
                }
                if (fieldWriteIndex == -1) continue

                val writeInsn = instructions[fieldWriteIndex] as TwoRegisterInstruction
                val valueReg = writeInsn.registerA
                val mutableMethod = mutableClassDefBy(classDef).methods.first {
                    it.name == method.name &&
                        it.parameterTypes == method.parameterTypes &&
                        it.returnType == method.returnType
                }
                mutableMethod.addInstruction(fieldWriteIndex, constOneInstruction(valueReg))
                patchedFactory = true
                return@classDefForEach
            }
        }

        if (!patchedFactory) {
            throw PatchException(
                "Enable custom tabs: could not find factory method initializing $managerType enabled flag",
            )
        }
    }
}
