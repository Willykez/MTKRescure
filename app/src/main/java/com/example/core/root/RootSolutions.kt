package com.example.core.root

/**
 * Strictly offline reference catalog for common Android root solutions.
 * Zero network calls, zero auto-downloads, zero bundled APKs/binaries.
 */
data class RootSolutionSpec(
    val id: String,
    val displayName: String,
    val targetImageHint: String,
    val androidSupport: String,
    val patchingNote: String,
    val cautionNote: String
)

object RootSolutions {
    val ALL: List<RootSolutionSpec> = listOf(
        RootSolutionSpec(
            id = "magisk",
            displayName = "Magisk",
            targetImageHint = "init_boot.img (Android 13+ GKI) or boot.img (legacy)",
            androidSupport = "Android 6.0+",
            patchingNote = "Install Magisk app on target or host phone, choose 'Select and Patch a File', and pick the exact stock image from your current firmware build.",
            cautionNote = "Do NOT relock the bootloader after flashing a Magisk-patched image."
        ),
        RootSolutionSpec(
            id = "kernelsu",
            displayName = "KernelSU",
            targetImageHint = "init_boot.img or boot.img (GKI 5.10+ kernels)",
            androidSupport = "GKI 2.0 (Android 12+)",
            patchingNote = "Matches LKM or GKI kernel images. Verify your kernel version matches before flashing to the active slot.",
            cautionNote = "Non-GKI vendor kernels require kernel source builds; LKM only patches matching GKI builds."
        ),
        RootSolutionSpec(
            id = "kernelsu_next",
            displayName = "KernelSU-Next",
            targetImageHint = "init_boot.img or boot.img (matching GKI / KMI)",
            androidSupport = "GKI 2.0 / Legacy backports",
            patchingNote = "Community fork with broader kernel support. Confirm KMI version (`uname -r`) matches the patched image.",
            cautionNote = "Never mix an Android 14 patched image onto an Android 13 vendor partition."
        ),
        RootSolutionSpec(
            id = "apatch",
            displayName = "APatch",
            targetImageHint = "boot.img (contains raw kernel, NOT init_boot.img)",
            androidSupport = "ARM64 Kernel 3.18 – 6.1",
            patchingNote = "Patches the kernel directly using a SuperKey passphrase. Remember your SuperKey — losing it prevents manager access.",
            cautionNote = "Always keep a verified stock boot.img backup before flashing kernel-level patches."
        )
    )
}
