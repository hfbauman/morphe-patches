/*
 * Original code credited to Hoo-dles (https://codeberg.org/hoodles/morphe-patches)
 * and MorpheApp (https://github.com/MorpheApp/morphe-patches), GPLv3.
 *
 * Updated for Morphe MicroG 8.0 (app.morphe.android.gms) and Google News 5.172.0.1046319940.
 */

package com.hfbauman.patches.googlenews

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction21c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction31c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.hfbauman.patches.googlenews.GoogleNewsConstants.COMPATIBILITY_GOOGLE_NEWS
import com.hfbauman.patches.googlenews.GoogleNewsConstants.DEFAULT_PATCHED_PACKAGE_NAME
import com.hfbauman.patches.googlenews.GoogleNewsConstants.EXTENSION_CLASS_DESCRIPTOR
import com.hfbauman.patches.googlenews.GoogleNewsConstants.GMS_CORE_PACKAGE_NAME
import com.hfbauman.patches.googlenews.GoogleNewsConstants.GMS_CORE_VENDOR_GROUP_ID
import com.hfbauman.patches.googlenews.GoogleNewsConstants.OLD_MICROG_PACKAGE_NAME
import com.hfbauman.patches.googlenews.GoogleNewsConstants.ORIGINAL_PACKAGE_NAME
import com.hfbauman.patches.googlenews.GoogleNewsConstants.SPOOFED_PACKAGE_SIGNATURE
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val MAIN_ACTIVITY_CLASS =
    "Lcom/google/apps/dots/android/app/activity/CurrentsStartActivity;"

private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

private val COMPONENT_TAGS = setOf(
    "application",
    "activity",
    "activity-alias",
    "service",
    "receiver",
    "provider",
)

private val CLASS_NAME_ATTRS = listOf(
    "android:name",
    "android:targetActivity",
    "android:backupAgent",
    "android:manageSpaceActivity",
)

private val MANIFEST_GMS_REPLACEMENTS = listOf(
    "com.google.android.c2dm" to "$GMS_CORE_VENDOR_GROUP_ID.android.c2dm",
    "com.google.android.gms.permission.AD_ID" to "$GMS_CORE_VENDOR_GROUP_ID.android.gms.permission.AD_ID",
    "com.google.android.providers.gsf.permission.READ_GSERVICES" to
        "$GMS_CORE_VENDOR_GROUP_ID.android.providers.gsf.permission.READ_GSERVICES",
    "com.google.android.libraries.photos.api.mars" to
        "$GMS_CORE_VENDOR_GROUP_ID.android.apps.photos.api.mars",
)

private fun qualifyRelativeClassName(raw: String, originalPkg: String): String {
    if (raw.isEmpty()) return raw
    if (raw.startsWith(".")) return "$originalPkg$raw"
    if (!raw.contains('.')) return "$originalPkg.$raw"
    return raw
}

private fun validateTargetPackage(raw: String?): String {
    val targetPkg = raw?.trim().orEmpty().ifEmpty { DEFAULT_PATCHED_PACKAGE_NAME }
    if (!PACKAGE_NAME_REGEX.matches(targetPkg)) {
        throw PatchException(
            "MicroG support: '$targetPkg' is not a valid Android package name (e.g. $DEFAULT_PATCHED_PACKAGE_NAME)",
        )
    }
    return targetPkg
}

private fun replaceGmsString(value: String): String {
    var updated = value
    for ((from, to) in MANIFEST_GMS_REPLACEMENTS) {
        if (updated.contains(from)) {
            updated = updated.replace(from, to)
        }
    }
    return updated
}

private fun ensureQueryPackage(doc: Document, queries: Element, packageName: String) {
    val existing = queries.getElementsByTagName("package")
    for (i in 0 until existing.length) {
        val el = existing.item(i) as? Element ?: continue
        if (el.getAttribute("android:name") == packageName) return
    }
    val pkgEl = doc.createElement("package")
    pkgEl.setAttribute("android:name", packageName)
    queries.appendChild(pkgEl)
}

private fun upsertMetaData(doc: Document, appNode: Element, name: String, value: String) {
    val existing = appNode.getElementsByTagName("meta-data")
    for (i in 0 until existing.length) {
        val el = existing.item(i) as? Element ?: continue
        if (el.getAttribute("android:name") == name) {
            el.setAttribute("android:value", value)
            return
        }
    }
    val meta = doc.createElement("meta-data")
    meta.setAttribute("android:name", name)
    meta.setAttribute("android:value", value)
    appNode.appendChild(meta)
}

private fun commonTransform(referencedString: String): String? = when (referencedString) {
    "com.google",
    "com.google.android.gms",
    in MicroGConstants.PERMISSIONS,
    in MicroGConstants.ACTIONS,
    in MicroGConstants.AUTHORITIES,
    in MicroGConstants.CAPABILITIES,
    -> referencedString.replace("com.google", GMS_CORE_VENDOR_GROUP_ID)

    "subscribedfeeds" -> "$GMS_CORE_VENDOR_GROUP_ID.subscribedfeeds"
    else -> null
}

private fun contentUrisTransform(str: String): String? {
    if (!str.startsWith("content://")) return null

    for (authority in MicroGConstants.AUTHORITIES) {
        val uriPrefix = "content://$authority"
        if (str.startsWith(uriPrefix)) {
            return str.replaceFirst(
                uriPrefix,
                "content://${authority.replace("com.google", GMS_CORE_VENDOR_GROUP_ID)}",
            )
        }
    }

    val subFeedsUriPrefix = "content://subscribedfeeds"
    if (str.startsWith(subFeedsUriPrefix)) {
        return str.replaceFirst(subFeedsUriPrefix, "content://$GMS_CORE_VENDOR_GROUP_ID.subscribedfeeds")
    }

    return null
}

private fun createMicroGSupportResourcePatch(getPackageName: () -> String?) = resourcePatch {
    execute {
        val targetPkg = validateTargetPackage(getPackageName())
        val renamePackage = targetPkg != ORIGINAL_PACKAGE_NAME

        document("AndroidManifest.xml").use { doc ->
            val manifest = doc.documentElement
            val allElements = doc.getElementsByTagName("*")

            for (i in 0 until allElements.length) {
                val node = allElements.item(i)
                if (node !is Element) continue
                val tag = node.tagName

                // Rewrite GMS / C2DM / GSF permissions and actions.
                if (node.hasAttribute("android:name")) {
                    val current = node.getAttribute("android:name")
                    val replaced = replaceGmsString(current)
                    if (replaced != current) {
                        node.setAttribute("android:name", replaced)
                    }
                }
                if (node.hasAttribute("android:permission")) {
                    val current = node.getAttribute("android:permission")
                    val replaced = replaceGmsString(current)
                    if (replaced != current) {
                        node.setAttribute("android:permission", replaced)
                    }
                }

                // Rewrite restrictedAccountType on <application>.
                if (tag == "application" && node.getAttribute("android:restrictedAccountType") == "com.google") {
                    node.setAttribute("android:restrictedAccountType", GMS_CORE_VENDOR_GROUP_ID)
                }

                if (!renamePackage) continue

                // Expand relative component class names before changing <manifest package="...">.
                if (tag in COMPONENT_TAGS) {
                    for (attr in CLASS_NAME_ATTRS) {
                        if (node.hasAttribute(attr)) {
                            val current = node.getAttribute(attr)
                            val qualified = qualifyRelativeClassName(current, ORIGINAL_PACKAGE_NAME)
                            if (qualified != current) {
                                node.setAttribute(attr, qualified)
                            }
                        }
                    }
                }

                if (node.hasAttribute("android:authorities")) {
                    val auth = node.getAttribute("android:authorities")
                    if (auth.startsWith(ORIGINAL_PACKAGE_NAME)) {
                        node.setAttribute(
                            "android:authorities",
                            targetPkg + auth.removePrefix(ORIGINAL_PACKAGE_NAME),
                        )
                    }
                }

                if (node.hasAttribute("android:taskAffinity")) {
                    val aff = node.getAttribute("android:taskAffinity")
                    if (aff.contains(ORIGINAL_PACKAGE_NAME)) {
                        node.setAttribute("android:taskAffinity", aff.replace(ORIGINAL_PACKAGE_NAME, targetPkg))
                    }
                }

                if (node.hasAttribute("android:process")) {
                    val proc = node.getAttribute("android:process")
                    if (proc == ORIGINAL_PACKAGE_NAME ||
                        proc.startsWith("$ORIGINAL_PACKAGE_NAME.") ||
                        proc.startsWith("$ORIGINAL_PACKAGE_NAME:")
                    ) {
                        node.setAttribute("android:process", proc.replaceFirst(ORIGINAL_PACKAGE_NAME, targetPkg))
                    }
                }

                if (node.hasAttribute("android:permission")) {
                    val perm = node.getAttribute("android:permission")
                    if (perm.startsWith("$ORIGINAL_PACKAGE_NAME.")) {
                        node.setAttribute("android:permission", perm.replaceFirst(ORIGINAL_PACKAGE_NAME, targetPkg))
                    }
                }

                if (tag == "permission" || tag == "uses-permission" || tag == "action") {
                    if (node.hasAttribute("android:name")) {
                        val name = node.getAttribute("android:name")
                        if (name.startsWith("$ORIGINAL_PACKAGE_NAME.")) {
                            node.setAttribute("android:name", name.replaceFirst(ORIGINAL_PACKAGE_NAME, targetPkg))
                        }
                    }
                }
            }

            if (renamePackage) {
                manifest.setAttribute("package", targetPkg)
            }

            // Ensure Android 11+ package visibility for MicroG 8.0 and legacy MicroG detection.
            val queriesNodes = manifest.getElementsByTagName("queries")
            val queries = if (queriesNodes.length > 0) {
                queriesNodes.item(0) as Element
            } else {
                doc.createElement("queries").also { manifest.appendChild(it) }
            }
            ensureQueryPackage(doc, queries, GMS_CORE_PACKAGE_NAME)
            ensureQueryPackage(doc, queries, OLD_MICROG_PACKAGE_NAME)

            // Add MicroG spoofing metadata.
            val appNode = manifest.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("MicroG support: AndroidManifest.xml is missing <application>")
            upsertMetaData(
                doc,
                appNode,
                "$GMS_CORE_PACKAGE_NAME.SPOOFED_PACKAGE_NAME",
                ORIGINAL_PACKAGE_NAME,
            )
            upsertMetaData(
                doc,
                appNode,
                "$GMS_CORE_PACKAGE_NAME.SPOOFED_PACKAGE_SIGNATURE",
                SPOOFED_PACKAGE_SIGNATURE,
            )
        }

        // Update syncadapter accountType from com.google -> app.morphe.
        document("res/xml/syncadapter.xml").use { doc ->
            val root = doc.documentElement
            if (root.getAttribute("android:accountType") == "com.google") {
                root.setAttribute("android:accountType", GMS_CORE_VENDOR_GROUP_ID)
            }
        }

        // Keep content_authority string resource aligned with the renamed SyncAdapterStubProvider.
        if (renamePackage) {
            document("res/values/strings.xml").use { doc ->
                val strings = doc.getElementsByTagName("string")
                for (i in 0 until strings.length) {
                    val node = strings.item(i) as? Element ?: continue
                    if (node.getAttribute("name") == "content_authority") {
                        node.textContent = targetPkg
                        break
                    }
                }
            }
        }

        println(
            "Google News MicroG support: vendor '$GMS_CORE_VENDOR_GROUP_ID', " +
                "package '$ORIGINAL_PACKAGE_NAME' -> '$targetPkg'",
        )
    }
}

@Suppress("unused")
val googleNewsMicroGSupportPatch = bytecodePatch(
    name = "MicroG support",
    description = "Allows Google News to run without root using Morphe MicroG 8.0 (app.morphe.android.gms) and a side-by-side package name.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_NEWS)

    val packageName by stringOption(
        key = "packageName",
        default = DEFAULT_PATCHED_PACKAGE_NAME,
        title = "Package name",
        description = "Package name for the patched Google News app. Use an app.morphe.* prefix for Morphe MicroG 8.0 side-by-side installs (or com.google.android.apps.magazines for root installs).",
    )

    dependsOn(createMicroGSupportResourcePatch { packageName })
    extendWith("extensions/googlenews.mpe")

    execute {
        // 1. Transform GMS / GSF / C2DM / Phenotype strings across all DEX classes.
        classDefForEach { classDef ->
            if (classDef.type == EXTENSION_CLASS_DESCRIPTOR) return@classDefForEach

            val mutableClass by lazy { mutableClassDefBy(classDef) }

            for (method in classDef.methods) {
                val implementation = method.implementation ?: continue
                val mutableMethod by lazy {
                    mutableClass.methods.first {
                        it.name == method.name &&
                            it.parameterTypes == method.parameterTypes &&
                            it.returnType == method.returnType
                    }
                }

                implementation.instructions.forEachIndexed { index, instruction ->
                    val stringRef = when (instruction) {
                        is Instruction21c -> instruction.reference as? StringReference
                        is Instruction31c -> instruction.reference as? StringReference
                        else -> null
                    } ?: return@forEachIndexed

                    val original = stringRef.string
                    val transformed = commonTransform(original)
                        ?: contentUrisTransform(original)
                        ?: return@forEachIndexed

                    val newRef = ImmutableStringReference(transformed)
                    when (instruction) {
                        is Instruction21c -> mutableMethod.replaceInstruction(
                            index,
                            BuilderInstruction21c(Opcode.CONST_STRING, instruction.registerA, newRef),
                        )

                        is Instruction31c -> mutableMethod.replaceInstruction(
                            index,
                            BuilderInstruction31c(Opcode.CONST_STRING_JUMBO, instruction.registerA, newRef),
                        )
                    }
                }
            }
        }

        // 2. Return status code 0 (ConnectionResult.SUCCESS) for Play Services availability checks.
        IsGooglePlayServicesAvailableObfuscatedFingerprint.method.addInstructions(
            0,
            """
                const/4 v0, 0x0
                return v0
            """,
        )

        listOf(
            GooglePlayUtilityFingerprint,
            IsGooglePlayServicesAvailableFingerprint,
            IsGooglePlayServicesAvailableProguardFingerprint,
            IsGooglePlayServicesAvailableLightFingerprint,
        ).forEach { fp ->
            fp.methodOrNull?.addInstructions(
                0,
                """
                    const/4 v0, 0x0
                    return v0
                """,
            )
        }

        // 3. Skip strict Play Services availability throwing check.
        ServiceCheckFingerprint.method.addInstructions(0, "return-void")

        // 4. Inject MicroG 8.0 check into the main activity superclass's onCreate(Bundle).
        fun findOnCreateOwner(classType: String): String? {
            var current: String? = classType
            while (current != null) {
                val clazz = classDefByOrNull(current) ?: return null
                if (clazz.methods.any {
                        it.name == "onCreate" &&
                            it.parameterTypes == listOf("Landroid/os/Bundle;") &&
                            it.returnType == "V"
                    }
                ) {
                    return current
                }
                current = clazz.superclass
            }
            return null
        }

        val onCreateOwner = findOnCreateOwner(MAIN_ACTIVITY_CLASS)
        val onCreateMethod = if (onCreateOwner != null) {
            mutableClassDefBy(onCreateOwner).methods.first {
                it.name == "onCreate" &&
                    it.parameterTypes == listOf("Landroid/os/Bundle;") &&
                    it.returnType == "V"
            }
        } else {
            StartActivityOnCreateFingerprint.method
        }

        onCreateMethod.addInstruction(
            0,
            "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS_DESCRIPTOR->" +
                "checkGmsCore(Landroid/app/Activity;)V",
        )

        // 5. Force isSystemProviderRequired = false for all CredentialOption.Builder calls if present.
        SetIsSystemProviderRequiredFingerprint.matchAllOrNull()
            ?.sortedByDescending { it.instructionMatches.first().index }
            ?.forEach { match ->
                val setIndex = match.instructionMatches.first().index
                val sysReqReg = match.method.getInstruction<Instruction35c>(setIndex).registerD
                val insn = if (sysReqReg < 16) "const/4 v$sysReqReg, 0x0" else "const/16 v$sysReqReg, 0x0"
                match.method.addInstruction(setIndex, insn)
            }
    }
}
