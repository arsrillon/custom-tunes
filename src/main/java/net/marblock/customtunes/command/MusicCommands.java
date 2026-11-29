package net.marblock.customtunes.command;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.network.chat.Component;
import net.marblock.customtunes.CustomTunes;

public final class MusicCommands {
	private MusicCommands() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
				dispatcher.register(ClientCommands.literal("music")
						.executes(context -> {
							CustomTunes.OPEN_SCREEN = true;
							return 1;
						})
						.then(ClientCommands.literal("play").executes(context -> {
							CustomTunes.PLAYER.play();
							context.getSource().sendFeedback(Component.translatable("command.custom-tunes.play"));
							return 1;
						}))
						.then(ClientCommands.literal("pause").executes(context -> {
							CustomTunes.PLAYER.pause();
							context.getSource().sendFeedback(Component.translatable("command.custom-tunes.pause"));
							return 1;
						}))
						.then(ClientCommands.literal("toggle").executes(context -> {
							CustomTunes.PLAYER.togglePlayback();
							context.getSource().sendFeedback(Component.translatable("command.custom-tunes.toggle"));
							return 1;
						}))
						.then(ClientCommands.literal("next").executes(context -> {
							CustomTunes.PLAYER.next();
							context.getSource().sendFeedback(Component.translatable("command.custom-tunes.next"));
							return 1;
						}))
						.then(ClientCommands.literal("prev").executes(context -> {
							CustomTunes.PLAYER.previous();
							context.getSource().sendFeedback(Component.translatable("command.custom-tunes.previous"));
							return 1;
						}))
						.then(ClientCommands.literal("rescan").executes(context -> {
							CustomTunes.PLAYER.rescan();
							context.getSource().sendFeedback(Component.translatable("command.custom-tunes.rescan"));
							return 1;
						}))));
	}
}
