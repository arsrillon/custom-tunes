package net.marblock.customtunes.screen;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.marblock.customtunes.CustomTunes;
import net.marblock.customtunes.config.ConfigManager;
import net.marblock.customtunes.library.TrackLibrary;
import net.marblock.customtunes.playback.AudioPlayerEngine;
import net.marblock.customtunes.playback.PlaybackController;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

public final class MusicPlayerScreen extends Screen {
	private static final int ROW_HEIGHT = 20;
	private EditBox searchBox;
	private Button shuffleButton;
	private Button repeatButton;
	private Button muteButton;
	private Button independentVolumeButton;
	private Button pauseOnDisconnectButton;
	private ValueSlider volumeSlider;
	private ValueSlider seekSlider;
	private int folderScroll;
	private int trackScroll;
	private int leftX;
	private int leftWidth;
	private int mainX;
	private int mainWidth;
	private int listTop;
	private int listBottom;

	public MusicPlayerScreen() {
		super(Component.translatable("screen.custom-tunes.title"));
	}

	@Override
	protected void init() {
		PlaybackController player = CustomTunes.PLAYER;
		leftX = 18;
		leftWidth = Math.min(170, Math.max(130, width / 4));
		mainX = leftX + leftWidth + 10;
		mainWidth = width - mainX - 18;
		listTop = 58;
		boolean compactControls = width < 840;
		listBottom = height - (compactControls ? 119 : 94);

		EditBox newSearchBox = new EditBox(font, mainX, 32, mainWidth, 20, Component.translatable("ui.custom-tunes.search"));
		newSearchBox.setMaxLength(128);
		newSearchBox.setValue(player.searchFilter());
		newSearchBox.setResponder(player::setSearchFilter);
		searchBox = addRenderableWidget(newSearchBox);
		addRenderableWidget(Button.builder(Component.translatable("ui.custom-tunes.refresh"), button -> {
			player.rescan();
			folderScroll = 0;
			trackScroll = 0;
		}).bounds(leftX, 32, leftWidth, 20).build());

		int gap = 4;
		Consumer<Button> shuffleAction = button -> {
			player.setShuffle(!player.config().shuffle);
			button.setMessage(shuffleLabel());
		};
		Consumer<Button> repeatAction = button -> {
			player.cycleRepeatMode();
			button.setMessage(repeatLabel());
		};
		Consumer<Button> muteAction = button -> {
			player.toggleMuteVanillaMusic();
			button.setMessage(muteLabel());
		};
		Consumer<Button> independentVolumeAction = button -> {
			player.toggleIndependentVolume();
			button.setMessage(independentVolumeLabel());
		};
		Consumer<Button> pauseOnDisconnectAction = button -> {
			ConfigManager config = player.config();
			config.pauseOnDisconnect = !config.pauseOnDisconnect;
			config.save();
			button.setMessage(pauseOnDisconnectLabel());
		};
		if (compactControls) {
			int firstRowWidth = width - 36 - gap * 3;
			int firstButtonWidth = firstRowWidth / 4;
			int buttonX = 18;
			int firstRowY = height - 94;
			addControlButton(Component.translatable("ui.custom-tunes.previous"), button -> player.previous(),
					buttonX, firstRowY, firstButtonWidth);
			buttonX += firstButtonWidth + gap;
			addControlButton(Component.translatable("ui.custom-tunes.play_pause"), button -> player.togglePlayback(),
					buttonX, firstRowY, firstButtonWidth);
			buttonX += firstButtonWidth + gap;
			addControlButton(Component.translatable("ui.custom-tunes.next"), button -> player.next(),
					buttonX, firstRowY, firstButtonWidth);
			buttonX += firstButtonWidth + gap;
			shuffleButton = addControlButton(shuffleLabel(), shuffleAction, buttonX, firstRowY,
					width - 18 - buttonX);

			int secondRowWidth = width - 36 - gap * 3;
			int secondButtonWidth = secondRowWidth / 4;
			buttonX = 18;
			int secondRowY = height - 69;
			repeatButton = addControlButton(repeatLabel(), repeatAction, buttonX, secondRowY, secondButtonWidth);
			buttonX += secondButtonWidth + gap;
			muteButton = addControlButton(muteLabel(), muteAction, buttonX, secondRowY, secondButtonWidth);
			buttonX += secondButtonWidth + gap;
			independentVolumeButton = addControlButton(independentVolumeLabel(), independentVolumeAction,
					buttonX, secondRowY, secondButtonWidth);
			buttonX += secondButtonWidth + gap;
			pauseOnDisconnectButton = addControlButton(pauseOnDisconnectLabel(), pauseOnDisconnectAction,
					buttonX, secondRowY, width - 18 - buttonX);
		} else {
			int buttonAreaWidth = width - 36 - gap * 7;
			int buttonWidth = buttonAreaWidth / 8;
			int buttonX = 18;
			int buttonY = height - 69;
			addControlButton(Component.translatable("ui.custom-tunes.previous"), button -> player.previous(),
					buttonX, buttonY, buttonWidth);
			buttonX += buttonWidth + gap;
			addControlButton(Component.translatable("ui.custom-tunes.play_pause"), button -> player.togglePlayback(),
					buttonX, buttonY, buttonWidth);
			buttonX += buttonWidth + gap;
			addControlButton(Component.translatable("ui.custom-tunes.next"), button -> player.next(),
					buttonX, buttonY, buttonWidth);
			buttonX += buttonWidth + gap;
			shuffleButton = addControlButton(shuffleLabel(), shuffleAction, buttonX, buttonY, buttonWidth);
			buttonX += buttonWidth + gap;
			repeatButton = addControlButton(repeatLabel(), repeatAction, buttonX, buttonY, buttonWidth);
			buttonX += buttonWidth + gap;
			muteButton = addControlButton(muteLabel(), muteAction, buttonX, buttonY, buttonWidth);
			buttonX += buttonWidth + gap;
			independentVolumeButton = addControlButton(independentVolumeLabel(), independentVolumeAction,
					buttonX, buttonY, buttonWidth);
			buttonX += buttonWidth + gap;
			pauseOnDisconnectButton = addControlButton(pauseOnDisconnectLabel(), pauseOnDisconnectAction,
					buttonX, buttonY, buttonAreaWidth - buttonWidth * 7);
		}

		int sliderY = height - 41;
		volumeSlider = new ValueSlider(18, sliderY, 170, 20, player.config().volume, value -> player.setVolume((float) value)) {
			@Override
			protected Component message(double sliderValue) {
				return Component.translatable("ui.custom-tunes.volume", Math.round(sliderValue * 100.0));
			}
		};
		addRenderableWidget(volumeSlider);
		int seekX = 196;
		int seekWidth = width - seekX - 18;
		seekSlider = new ValueSlider(seekX, sliderY, seekWidth, 20, seekValue(), value -> {
			float duration = player.durationSeconds();
			if (duration > 0.0f) {
				player.seek((float) (duration * value));
			}
		}) {
			@Override
			protected Component message(double sliderValue) {
				float duration = player.durationSeconds();
				return Component.translatable("ui.custom-tunes.timeline",
						formatTime((float) (duration * sliderValue)), formatTime(duration));
			}
		};
		addRenderableWidget(seekSlider);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		if (volumeSlider != null && !volumeSlider.dragging()) {
			volumeSlider.syncValue(CustomTunes.PLAYER.config().volume);
		}
		if (seekSlider != null && !seekSlider.dragging()) {
			seekSlider.syncValue(seekValue());
		}
		int mouseX = graphics.mouseX();
		int mouseY = graphics.mouseY();
		graphics.fill(10, 8, width - 10, height - 8, 0xE0101319);
		graphics.text(font, title, 18, 13, 0xFFFFFFFF);
		graphics.fill(leftX, 56, leftX + leftWidth, listBottom, 0xB01B2029);
		graphics.fill(mainX, 56, mainX + mainWidth, listBottom, 0xB01B2029);
		drawFolders(graphics, mouseX, mouseY);
		drawTracks(graphics, mouseX, mouseY);
		super.extractRenderState(graphics);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			int mouseX = (int) event.x();
			int mouseY = (int) event.y();
			int visibleListBottom = listTop + Math.max(0, (listBottom - listTop) / ROW_HEIGHT) * ROW_HEIGHT;
			if (mouseY >= listTop && mouseY < visibleListBottom && mouseX >= leftX && mouseX < leftX + leftWidth) {
				List<TrackLibrary.Folder> folders = CustomTunes.LIBRARY.folders();
				int index = folderScroll + (mouseY - listTop) / ROW_HEIGHT;
				if (index >= 0 && index < folders.size()) {
					CustomTunes.PLAYER.setActiveFolder(folders.get(index).key());
					trackScroll = 0;
					return true;
				}
			}
			if (mouseY >= listTop && mouseY < visibleListBottom && mouseX >= mainX && mouseX < mainX + mainWidth) {
				List<TrackLibrary.Track> tracks = CustomTunes.PLAYER.visibleTracks();
				int index = trackScroll + (mouseY - listTop) / ROW_HEIGHT;
				if (index >= 0 && index < tracks.size()) {
					CustomTunes.PLAYER.playTrack(tracks.get(index));
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (mouseY >= listTop && mouseY < listBottom) {
			if (mouseX >= leftX && mouseX < leftX + leftWidth) {
				folderScroll = clampScroll(folderScroll - (int) Math.signum(verticalAmount), CustomTunes.LIBRARY.folders().size());
				return true;
			}
			if (mouseX >= mainX && mouseX < mainX + mainWidth) {
				trackScroll = clampScroll(trackScroll - (int) Math.signum(verticalAmount), CustomTunes.PLAYER.visibleTracks().size());
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	private void drawFolders(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		List<TrackLibrary.Folder> folders = CustomTunes.LIBRARY.folders();
		int visibleRows = Math.max(0, (listBottom - listTop) / ROW_HEIGHT);
		folderScroll = clampScroll(folderScroll, folders.size());
		for (int row = 0; row < visibleRows && folderScroll + row < folders.size(); row++) {
			TrackLibrary.Folder folder = folders.get(folderScroll + row);
			int y = listTop + row * ROW_HEIGHT;
			boolean selected = folder.key().equals(CustomTunes.PLAYER.activeFolder());
			boolean hovered = mouseX >= leftX && mouseX < leftX + leftWidth && mouseY >= y && mouseY < y + ROW_HEIGHT;
			if (selected || hovered) {
				graphics.fill(leftX + 2, y, leftX + leftWidth - 2, y + ROW_HEIGHT, selected ? 0xB03C587A : 0x70405068);
			}
			String name = switch (folder.key()) {
				case "" -> Component.translatable("folder.custom-tunes.all_tracks").getString();
				case "/" -> Component.translatable("folder.custom-tunes.root").getString();
				default -> folder.name();
			};
			String label = name + " (" + folder.trackCount() + ")";
			graphics.text(font, font.plainSubstrByWidth(label, leftWidth - 12), leftX + 7, y + 6, 0xFFE5EAF2);
		}
	}

	private void drawTracks(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		List<TrackLibrary.Track> tracks = CustomTunes.PLAYER.visibleTracks();
		int visibleRows = Math.max(0, (listBottom - listTop) / ROW_HEIGHT);
		trackScroll = clampScroll(trackScroll, tracks.size());
		if (CustomTunes.LIBRARY.tracks().isEmpty()) {
			int centerX = mainX + mainWidth / 2;
			graphics.centeredText(font, Component.translatable("ui.custom-tunes.empty_library"), centerX, listTop + 8, 0xFFB7C0CD);
			graphics.centeredText(font, Component.translatable("ui.custom-tunes.empty_library.formats"), centerX, listTop + 20, 0xFFB7C0CD);
			graphics.centeredText(font, Component.translatable("ui.custom-tunes.empty_library.formats_more"), centerX, listTop + 32, 0xFFB7C0CD);
			graphics.centeredText(font, Component.translatable("ui.custom-tunes.empty_library.folder"), centerX, listTop + 44, 0xFFB7C0CD);
			return;
		}
		if (tracks.isEmpty()) {
			graphics.centeredText(font, Component.translatable("ui.custom-tunes.no_matches"), mainX + mainWidth / 2, listTop + 18, 0xFFB7C0CD);
			return;
		}
		TrackLibrary.Track current = CustomTunes.PLAYER.currentTrack();
		for (int row = 0; row < visibleRows && trackScroll + row < tracks.size(); row++) {
			TrackLibrary.Track track = tracks.get(trackScroll + row);
			int y = listTop + row * ROW_HEIGHT;
			boolean selected = current != null && current.relativePath().equalsIgnoreCase(track.relativePath());
			boolean hovered = mouseX >= mainX && mouseX < mainX + mainWidth && mouseY >= y && mouseY < y + ROW_HEIGHT;
			if (selected || hovered) {
				graphics.fill(mainX + 2, y, mainX + mainWidth - 2, y + ROW_HEIGHT, selected ? 0xB03C587A : 0x70405068);
			}
			String formatBadge = track.format().badge();
			int badgeWidth = font.width(formatBadge);
			graphics.text(font, font.plainSubstrByWidth(track.title(), Math.max(0, mainWidth - badgeWidth - 28)), mainX + 8, y + 6,
					selected ? 0xFFFFFFFF : 0xFFE5EAF2);
			graphics.text(font, formatBadge, mainX + mainWidth - badgeWidth - 8, y + 6, 0xFF9AA5B4);
		}
	}

	private int clampScroll(int current, int itemCount) {
		int visibleRows = Math.max(0, (listBottom - listTop) / ROW_HEIGHT);
		return Math.max(0, Math.min(current, Math.max(0, itemCount - visibleRows)));
	}

	private Button addControlButton(Component message, Consumer<Button> onPress, int x, int y, int buttonWidth) {
		return addRenderableWidget(Button.builder(message, onPress::accept)
				.bounds(x, y, buttonWidth, 20)
				.build());
	}

	private double seekValue() {
		float duration = CustomTunes.PLAYER.durationSeconds();
		return duration > 0.0f ? Math.max(0.0f, Math.min(1.0f, CustomTunes.PLAYER.positionSeconds() / duration)) : 0.0;
	}

	private Component shuffleLabel() {
		return Component.translatable(CustomTunes.PLAYER.config().shuffle ? "ui.custom-tunes.shuffle_on" : "ui.custom-tunes.shuffle_off");
	}

	private Component repeatLabel() {
		ConfigManager.RepeatMode mode = CustomTunes.PLAYER.config().repeatMode;
		return Component.translatable("ui.custom-tunes.repeat", Component.translatable("ui.custom-tunes.repeat_mode." + mode.name().toLowerCase()));
	}

	private Component muteLabel() {
		return Component.translatable(CustomTunes.PLAYER.config().muteVanillaMusic
				? "ui.custom-tunes.mute_vanilla_on" : "ui.custom-tunes.mute_vanilla_off");
	}

	private Component independentVolumeLabel() {
		return Component.translatable(CustomTunes.PLAYER.config().independentVolume
				? "ui.custom-tunes.independent_volume_on" : "ui.custom-tunes.independent_volume_off");
	}

	private Component pauseOnDisconnectLabel() {
		return Component.translatable(CustomTunes.PLAYER.config().pauseOnDisconnect
				? "ui.custom-tunes.pause_on_disconnect_on" : "ui.custom-tunes.pause_on_disconnect_off");
	}

	private static String formatTime(float seconds) {
		int totalSeconds = Math.max(0, (int) seconds);
		return String.format("%02d:%02d", totalSeconds / 60, totalSeconds % 60);
	}

	private abstract static class ValueSlider extends AbstractSliderButton {
		private final DoubleConsumer releaseAction;
		private boolean dragging;

		private ValueSlider(int x, int y, int width, int height, double value, DoubleConsumer releaseAction) {
			super(x, y, width, height, Component.empty(), value);
			this.releaseAction = releaseAction;
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(message(value));
		}

		@Override
		protected void applyValue() {
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			dragging = true;
			super.onClick(event, doubleClick);
		}

		@Override
		public void onRelease(MouseButtonEvent event) {
			super.onRelease(event);
			dragging = false;
			releaseAction.accept(value);
		}

		private boolean dragging() {
			return dragging;
		}

		private void syncValue(double newValue) {
			setValue(newValue);
			updateMessage();
		}

		protected abstract Component message(double sliderValue);
	}
}
