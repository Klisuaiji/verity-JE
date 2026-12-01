package varmite.verity.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import varmite.verity.Verity;

/**
 * Plays the bundled intro movie ({@code assets/verity/textures/intro/frame_XXXX.png})
 * at 24 fps with its own audio track, then returns to the previous screen.
 *
 * <p>Frames are numbered from {@code 0000}, so the frame index is zero based. The music
 * volume is temporarily muted and restored on exit — the earlier version saved the muted
 * value into {@code options.txt}, which silently disabled music forever.
 */
public class IntroVideoScreen extends Screen {
    private static final ResourceLocation AUDIO_ID =
            ResourceLocation.fromNamespaceAndPath(Verity.MOD_ID, "intro_video_audio");
    private static final int FPS = 24;
    /** frame_0000.png .. frame_0248.png */
    private static final int TOTAL_FRAMES = 249;
    private static final float ASPECT = 16.0F / 9.0F;

    private final Screen previousScreen;
    private long startTime;
    private boolean videoStarted;
    private double previousMusicVolume = -1.0;

    public IntroVideoScreen(Screen previousScreen) {
        super(Component.translatable("verity.msg.intro_video"));
        this.previousScreen = previousScreen;
    }

    @Override
    protected void init() {
        super.init();
        if (this.videoStarted) {
            return;
        }
        this.startTime = System.currentTimeMillis();
        SoundEvent audio = SoundEvent.createVariableRangeEvent(AUDIO_ID);
        this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(audio, 1.0F, 1.0F));
        Minecraft client = Minecraft.getInstance();
        this.previousMusicVolume = client.options.getSoundSourceVolume(SoundSource.MUSIC);
        client.options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(0.0);
        this.videoStarted = true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int frame = (int) ((System.currentTimeMillis() - this.startTime) * FPS / 1000L);
        if (frame >= TOTAL_FRAMES) {
            this.skip();
            return;
        }
        ResourceLocation frameTexture = ResourceLocation.fromNamespaceAndPath(
                Verity.MOD_ID, String.format("textures/intro/frame_%04d.png", frame));
        int drawWidth = this.width;
        int drawHeight = (int) (this.width / ASPECT);
        if (drawHeight > this.height) {
            drawHeight = this.height;
            drawWidth = (int) (this.height * ASPECT);
        }
        graphics.blit(frameTexture, (this.width - drawWidth) / 2, (this.height - drawHeight) / 2,
                0.0F, 0.0F, drawWidth, drawHeight, drawWidth, drawHeight);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) { // ESC
            this.skip();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        this.skip();
    }

    @Override
    public void removed() {
        this.restoreMusicVolume();
        super.removed();
    }

    /** Stops the audio, restores the music volume and returns to the previous screen. */
    private void skip() {
        this.minecraft.getSoundManager().stop(AUDIO_ID, SoundSource.MASTER);
        this.restoreMusicVolume();
        this.minecraft.setScreen(this.previousScreen);
    }

    private void restoreMusicVolume() {
        if (this.previousMusicVolume < 0.0) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        client.options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(this.previousMusicVolume);
        this.previousMusicVolume = -1.0;
    }
}
