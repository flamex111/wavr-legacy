import { Monitor } from 'lucide-react';
import { useEffect, useState } from 'react';
import { PageHeader } from '@/components/PageHeader';
import { desktop, useDesktopSettings, useSetDesktopSettings } from '@/desktop';
import { Toggle } from './IntegrationSettings';
import { settingsUi } from './settingsStyles';

/** Desktop app window and tray/menu bar behaviour. */
export default function DesktopSettingsPage() {
  const settings = useDesktopSettings();
  const set = useSetDesktopSettings();
  const mac = desktop?.platform === 'darwin';
  const [mirror, setMirror] = useState<boolean | null>(null);
  useEffect(() => { void desktop?.spotifyMirror?.state().then((s) => setMirror(s ? s.enabled : null)); }, []);

  return (
    <div className={settingsUi.centered}>
      <PageHeader title="Desktop" back fallback="/settings" />
      <div className={settingsUi.body}>
        <section className={settingsUi.group}>
          <Toggle
            label={mac ? 'Keep in Menu Bar When Closed' : 'Keep in System Tray When Closed'}
            detail={
              mac
                ? 'Closing the window keeps the music playing. Quit from the menu bar icon or with ⌘Q.'
                : 'Closing the window keeps the music playing. Quit from the tray icon.'
            }
            icon={<Monitor size={18} />}
            checked={settings.data?.closeToTray ?? true}
            onChange={(on) => set.mutate({ closeToTray: on })}
          />
        </section>
        {desktop?.spotifyMirror && (
          <section className={settingsUi.group}>
            <Toggle
              label="Spotify Background Player"
              detail="Plays the same song muted in a hidden Spotify web player, so Spotify counts your listening. Same as the Android app."
              icon={<Monitor size={18} />}
              checked={mirror ?? true}
              onChange={(on) => { setMirror(on); void desktop.spotifyMirror?.setEnabled(on); }}
            />
          </section>
        )}
      </div>
    </div>
  );
}
