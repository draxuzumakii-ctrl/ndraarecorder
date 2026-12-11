/**
 * @license
 * SPDX-License-Identifier: Apache-2.0
 */

import { useEffect, useState } from 'react';
import { Film, Home, Info, Settings } from 'lucide-react';
import { AboutView } from './components/AboutView';
import { FloatingPillOverlay } from './components/FloatingPillOverlay';
import { GalleryView } from './components/GalleryView';
import { HomeDashboard } from './components/HomeDashboard';
import { SettingsView } from './components/SettingsView';
import { DEFAULT_CONFIG, formatDurationMs } from './engine/configDefaults';
import { useRecorderController } from './engine/recorderController';
import { AppRoute } from './types/recorder';

export default function App() {
  const [route, setRoute] = useState<AppRoute>('home');
  const [overlayHiddenByUser, setOverlayHiddenByUser] = useState(false);

  const controller = useRecorderController();
  const { config, status } = controller;

  const isRecordingOrPaused = status === 'RECORDING' || status === 'PAUSED';

  // Sync hide-during-capture setting whenever a recording begins
  useEffect(() => {
    if (status === 'PREPARING') {
      setOverlayHiddenByUser(config.overlayHideDuringCapture);
    }
    if (status === 'IDLE' || status === 'COMPLETED') {
      setOverlayHiddenByUser(false);
    }
  }, [status, config.overlayHideDuringCapture]);

  const navItems: { id: AppRoute; label: string; icon: typeof Home; badge?: number }[] = [
    { id: 'home', label: 'Home', icon: Home },
    {
      id: 'gallery',
      label: 'Gallery',
      icon: Film,
      badge: controller.recordings.length > 0 ? controller.recordings.length : undefined,
    },
    { id: 'settings', label: 'Settings', icon: Settings },
    { id: 'about', label: 'About', icon: Info },
  ];

  const handlePauseResume = () => {
    if (status === 'PAUSED') {
      controller.resumeRecording();
    } else if (status === 'RECORDING') {
      controller.pauseRecording();
    }
  };

  return (
    <div
      className={`min-h-screen bg-[#262A2F] text-[#F1F3F5] ${
        config.reducedAnimations ? 'reduced-motion' : ''
      } ${config.accentIntensity === 'vivid' ? '[--accent-ember:#FF3B30]' : ''}`}
    >
      <div className="mx-auto flex max-w-7xl flex-col lg:flex-row">
        {/* Desktop Studio Navigation Rail */}
        <aside className="hidden lg:sticky lg:top-0 lg:flex lg:h-screen lg:w-60 lg:shrink-0 lg:flex-col lg:justify-between lg:border-r lg:border-white/[0.06] lg:px-5 lg:py-7">
          <div className="space-y-8">
            <div className="flex items-center gap-3 px-2">
              <div className="neu-raised-sm flex h-9 w-9 shrink-0 items-center justify-center rounded-xl">
                <svg viewBox="0 0 28 28" className="h-5 w-5" fill="none" aria-hidden="true">
                  <rect
                    x="3"
                    y="5"
                    width="22"
                    height="18"
                    rx="4.5"
                    stroke="#F1F3F5"
                    strokeWidth="2"
                  />
                  <circle cx="14" cy="14" r="4" fill="#E53935" />
                </svg>
              </div>
              <span className="font-display text-base font-bold tracking-tight text-[#F1F3F5] whitespace-nowrap">
                NDRARECORDER
              </span>
            </div>

            <nav aria-label="Main Navigation" className="space-y-2">
              {navItems.map((item) => {
                const Icon = item.icon;
                const active = route === item.id;
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => setRoute(item.id)}
                    className={`flex min-h-[46px] w-full items-center justify-between rounded-xl px-3.5 py-2.5 text-sm font-medium transition-all duration-150 whitespace-nowrap cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FF4D4D] ${
                      active
                        ? 'neu-inset text-[#F1F3F5] ring-1 ring-[#E53935]/50'
                        : 'text-[#9AA1AA] hover:bg-white/[0.03] hover:text-[#F1F3F5]'
                    }`}
                  >
                    <span className="flex items-center gap-3">
                      <Icon
                        className={`h-4 w-4 ${active ? 'text-[#FF4D4D]' : 'text-[#7C848E]'}`}
                      />
                      {item.label}
                    </span>
                    {item.badge !== undefined ? (
                      <span className="font-mono-tabular text-xs text-[#9AA1AA]">
                        {item.badge}
                      </span>
                    ) : null}
                  </button>
                );
              })}
            </nav>
          </div>

          {/* Active Session Quick Status in Rail */}
          <div className="space-y-3">
            {isRecordingOrPaused ? (
              <button
                type="button"
                onClick={() => setRoute('home')}
                className="neu-raised-sm w-full rounded-xl p-3.5 text-left cursor-pointer"
              >
                <div className="flex items-center justify-between text-xs font-semibold">
                  <span className="text-[#FF4D4D]">
                    {status === 'PAUSED' ? 'PAUSED' : 'RECORDING'}
                  </span>
                  <span className="font-mono-tabular text-[#F1F3F5]">
                    {formatDurationMs(controller.elapsedMs)}
                  </span>
                </div>
                <div className="font-mono-tabular mt-1 text-[11px] text-[#9AA1AA]">
                  {controller.performance.actualFps} FPS · {controller.bookmarks.length} bookmark
                </div>
              </button>
            ) : null}
            <div className="px-2 text-[11px] text-[#7C848E]">
              Dark Soft UI · Local Studio
            </div>
          </div>
        </aside>

        {/* Main Scrollable Workspace */}
        <main className="min-w-0 flex-1 px-4 pb-24 pt-5 sm:px-6 sm:pt-7 lg:px-8 lg:pb-10">
          {route === 'home' ? (
            <HomeDashboard
              config={controller.config}
              status={controller.status}
              capabilities={controller.capabilities}
              elapsedMs={controller.elapsedMs}
              bookmarks={controller.bookmarks}
              audioMeter={controller.audioMeter}
              isMicTesting={controller.isMicTesting}
              previewStream={controller.previewStream}
              performance={controller.performance}
              recoverySessions={controller.recoverySessions}
              activeError={controller.activeError}
              noticeMessage={controller.noticeMessage}
              overlayHiddenByUser={overlayHiddenByUser}
              onStartRecording={() => void controller.startRecording()}
              onStopRecording={controller.stopRecording}
              onPauseRecording={controller.pauseRecording}
              onResumeRecording={controller.resumeRecording}
              onAddBookmark={() => controller.addBookmark()}
              onToggleMicTest={controller.toggleMicTest}
              onUpdateConfig={controller.updateConfig}
              onApplyPreset={controller.applySmartPreset}
              onApplyThermalStepDown={controller.applyThermalStepDown}
              onDismissThermalAlert={controller.dismissThermalAlert}
              onRecoverSession={controller.handleRecoverSession}
              onDiscardRecovery={controller.handleDiscardRecovery}
              onClearError={controller.clearError}
              onClearNotice={controller.clearNotice}
              onRestoreOverlay={() => setOverlayHiddenByUser(false)}
              onOpenSettings={() => setRoute('settings')}
            />
          ) : null}

          {route === 'gallery' ? (
            <GalleryView
              recordings={controller.recordings}
              webShareSupported={Boolean(controller.capabilities?.webShareSupported)}
              onDeleteRecording={controller.handleDeleteRecording}
              onUpdateBookmarks={controller.handleUpdateRecordingBookmarks}
              onSaveTrimmedEntry={controller.handleSaveRecordingEntry}
              onGoHome={() => setRoute('home')}
            />
          ) : null}

          {route === 'settings' ? (
            <SettingsView
              config={controller.config}
              status={controller.status}
              capabilities={controller.capabilities}
              recoverySessions={controller.recoverySessions}
              onUpdateConfig={controller.updateConfig}
              onApplyPreset={controller.applySmartPreset}
              onDiscardRecovery={controller.handleDiscardRecovery}
              onResetDefaults={() => controller.updateConfig(DEFAULT_CONFIG)}
            />
          ) : null}

          {route === 'about' ? (
            <AboutView
              capabilities={controller.capabilities}
              onRefreshCapabilities={controller.refreshCapabilities}
            />
          ) : null}
        </main>
      </div>

      {/* Mobile Bottom Navigation Bar (4 tabs, <=15% height cap) */}
      <nav
        aria-label="Bottom Navigation"
        className="fixed bottom-0 left-0 right-0 z-40 border-t border-white/[0.07] bg-[#22262B]/95 backdrop-blur-md lg:hidden"
      >
        <div className="mx-auto grid h-16 max-w-lg grid-cols-4 items-center px-2">
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = route === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setRoute(item.id)}
                className="relative flex min-h-[48px] flex-col items-center justify-center gap-1 rounded-xl text-[11px] font-medium transition-colors cursor-pointer"
              >
                <Icon
                  className={`h-5 w-5 ${active ? 'text-[#FF4D4D]' : 'text-[#8C949E]'}`}
                />
                <span className={active ? 'text-[#F1F3F5]' : 'text-[#8C949E]'}>
                  {item.label}
                </span>
                {item.badge !== undefined ? (
                  <span className="font-mono-tabular absolute right-4 top-1.5 text-[10px] font-semibold text-[#FF4D4D]">
                    {item.badge}
                  </span>
                ) : null}
              </button>
            );
          })}
        </div>
      </nav>

      {/* Global Draggable Floating Pill & Radial Menu */}
      <FloatingPillOverlay
        visible={config.overlayEnabled}
        status={controller.status}
        elapsedMs={controller.elapsedMs}
        actualFps={controller.performance.actualFps}
        micEnabled={config.micEnabled}
        micMuted={config.micMuted}
        bookmarkCount={controller.bookmarks.length}
        autoDim={config.overlayAutoDim}
        opacity={config.overlayOpacity}
        hiddenByUser={overlayHiddenByUser}
        documentPipSupported={Boolean(controller.capabilities?.documentPipSupported)}
        preferPip={config.overlayPreferPip}
        onStop={controller.stopRecording}
        onPauseResume={handlePauseResume}
        onToggleMicMute={() => controller.updateConfig({ micMuted: !config.micMuted })}
        onBookmark={() => controller.addBookmark()}
        onHideOverlay={() => setOverlayHiddenByUser(true)}
      />
    </div>
  );
}
