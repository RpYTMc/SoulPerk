package rp.soulperk;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.ResourceLocation;

/**
 * Persistent data attachments. Registered when this class is first touched from onInitialize,
 * which is before any player NBT is read (unknown ids would otherwise be dropped on load).
 */
public final class PerkAttachments {
	/** Perk level 1..3. Persistent, NOT copyOnDeath: dropped on death, copied on End exit, survives relog. */
	public static final AttachmentType<Integer> PERK =
			AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath(SoulPerk.MOD_ID, "perk"), Codec.INT);

	/** Player preferences. Persistent and copied on death. */
	public static final AttachmentType<PerkPrefs> PREFS =
			AttachmentRegistry.create(ResourceLocation.fromNamespaceAndPath(SoulPerk.MOD_ID, "prefs"),
					builder -> builder.persistent(PerkPrefs.CODEC).copyOnDeath());

	private PerkAttachments() {
	}

	public static void init() {
		// touching the class registers the static fields
	}
}
