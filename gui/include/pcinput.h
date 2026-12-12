// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL
//
// C1 Cloud Station: PC-style keyboard + mouse for a streamed PS5, so a PS5 game plays like its PC port.
//  - mouse movement drives the right stick (camera / aim), the cursor is hidden and kept in the window
//  - mouse buttons, the wheel and Shift / Ctrl / Alt / Tab / Caps Lock can be PS buttons
//  - a "driving mode" key swaps in a second set of binds (e.g. W = R2 gas, S = L2 brake, Space = R1)
//  - an optional "get in / out" key (e.g. F) keeps its own bind and also flips driving mode on each press
//  - while the aim input (right mouse) is held on foot, aim_binds override some keys (e.g. E = Cross to talk)
//  - letter / digit / punctuation keys are read by their position, so a Thai (or any) layout still works
// Off unless the profile has pc_controls/enabled = true (the C1 app writes it); then it replaces chiaki-ng's
// own keymap and mouse-touchpad handling for this session.

#ifndef CHIAKI_PCINPUT_H
#define CHIAKI_PCINPUT_H

#include <chiaki/controller.h>

#include <QHash>
#include <QList>
#include <QObject>
#include <QPointF>
#include <QSet>
#include <QString>

class QKeyEvent;
class QMouseEvent;
class QTimer;
class QWheelEvent;
class QWindow;
class Settings;

struct PcControlsConfig
{
	bool enabled = false;
	QString binds;          // "W=ls_up;S=ls_down;MouseLeft=r2;Shift=cross;..."
	QString drive_binds;    // used instead of binds for the same inputs while driving mode is on
	QString drive_toggle;   // key name, e.g. "CapsLock"; empty = no driving mode
	QString drive_auto;     // key name, e.g. "F": still sends its bind, and each press also flips driving mode
	QString aim_binds;      // override binds while aim_key is held (on foot only)
	QString aim_key;        // input name, e.g. "MouseRight"; empty = no aim layer
	double mouse_sens = 1.0;
	double mouse_deadzone = 0.2;   // games ignore small stick values: start mouse look just past that
	bool invert_y = false;

	static PcControlsConfig Load(Settings *settings);
};

class PcInput : public QObject
{
	Q_OBJECT

	public:
		PcInput(const PcControlsConfig &config, QObject *parent = nullptr);

		bool Enabled() const { return enabled; }
		bool Driving() const { return driving; }
		QString DriveToggleName() const { return drive_toggle_name; }
		QString DriveAutoName() const { return drive_auto_name; }

		// Each returns true when the event was used (the caller then does nothing else with it).
		bool KeyEvent(QKeyEvent *event);
		bool MouseButtonEvent(QMouseEvent *event, bool press);
		bool MouseMoveEvent(QMouseEvent *event, QWindow *window);
		bool WheelEvent(QWheelEvent *event);

		// Stream menu open / window lost focus: let go of everything and stop holding the mouse.
		void SetPaused(bool paused);
		void ReleaseAll();

		// The keyboard + mouse part of the controller state.
		const ChiakiControllerState &State() const { return state; }

		// Exposed for tests / logs.
		static int InputCode(const QString &name);
		static int TargetCode(const QString &name);
		static int NormalizeKey(int qt_key, quint32 native_virtual_key);

	signals:
		void StateChanged();
		void DrivingChanged(bool driving);

	private:
		void Recompute();
		void MouseTick();
		void Press(int input);
		void Release(int input);
		static QHash<int, QList<int>> ParseBinds(const QString &text);

		bool enabled = false;
		bool paused = false;
		bool driving = false;
		int drive_toggle = 0;
		QString drive_toggle_name;
		int drive_auto = 0;
		QString drive_auto_name;
		QHash<int, QList<int>> binds;
		QHash<int, QList<int>> drive_binds;
		QHash<int, QList<int>> aim_binds;
		int aim_key = 0;
		QSet<int> aim_held;   // pressed while aiming: keep the aim bind until released
		QSet<int> held;
		ChiakiControllerState state;

		// mouse look
		double sens = 1.0;
		double deadzone = 0.2;
		bool invert_y = false;
		bool mouse_look = false;
		QTimer *mouse_timer = nullptr;
		double acc_x = 0, acc_y = 0;          // pixels moved since the last tick
		double vel_x = 0, vel_y = 0;          // smoothed pixels per ms
		int idle_ticks = 0;
		int16_t mouse_rx = 0, mouse_ry = 0;
};

#endif // CHIAKI_PCINPUT_H
