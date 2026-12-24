<script setup lang="ts">
// A theme with a panel style as a screen wears it: the bar at the left (NavRail.kt), rounded panels, tabs and room
// rows as on the Home starter page, a tile, the home panel and a pop-up over the dimmed page. Under it, the bottom bar
// that a narrow screen gets instead, the only place for `nav_on`. The parent sets the colours.
import MdiIcon from './MdiIcon.vue'

const navItems = [
  { icon: 'home', title: 'Home' },
  { icon: 'thermostat', title: 'Climate' },
  { icon: 'music', title: 'Music' },
]
const rooms = [
  { name: 'Living room', state: '60%', isOn: true },
  { name: 'Bedroom', state: 'Off', isOn: false },
]
</script>

<template>
  <div>
    <div class="panel-preview">
      <div class="top">
        <span class="when">12:34</span>
        <span class="grow" />
        <MdiIcon name="battery" :size="14" class="stat" />
        <span class="outside">14°</span>
      </div>
      <div class="rail">
        <span v-for="(item, index) in navItems" :key="item.title" class="nav" :class="{ on: index === 0 }">
          <MdiIcon :name="item.icon" :size="18" />{{ item.title }}
        </span>
        <span class="nav settings"><MdiIcon name="cog" :size="18" />Settings</span>
      </div>
      <div class="body">
        <div class="column">
          <div class="panel">
            <span class="clock">12:34</span>
            <span class="soft">Sunday 24 May</span>
            <span class="weather">
              <MdiIcon name="weather-partly-cloudy" :size="24" class="sun" />14°
              <small class="dim">Partly cloudy</small>
            </span>
          </div>
          <div class="panel playing">
            <span class="art"><MdiIcon name="music" :size="20" /></span>
            <span class="grow song">Clair de Lune<small class="soft">Debussy</small></span>
            <span class="play"><MdiIcon name="pause" :size="16" /></span>
            <span class="track"><i /></span>
          </div>
          <div class="home">
            <span class="home-label">Home</span>
            <div class="home-strip"><span>Alex</span><span>Sam</span></div>
          </div>
        </div>
        <div class="column">
          <div class="tabs"><span class="on">Rooms</span><span>Scenes</span><span>Cameras</span></div>
          <div v-for="room in rooms" :key="room.name" class="panel room">
            <MdiIcon name="sofa" :size="18" class="soft" />
            <span class="grow">{{ room.name }}<small class="soft">{{ room.state }}</small></span>
            <span class="slider"><i v-if="room.isOn" /></span>
            <span class="switch" :class="{ on: room.isOn }" />
          </div>
          <div class="tiles">
            <div class="tile">
              <div class="tile-head">Fan</div>
              <i class="tile-line" />
              <div class="tile-in"><MdiIcon name="fan" :size="22" class="dim" /><span class="soft">Off</span></div>
            </div>
            <div class="behind">
              <div class="pop-up">
                Pop-up
                <div class="badges">
                  <span class="key">Key</span><span class="warn">Warn</span><span class="danger">Alert</span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
    <div class="narrow">
      <span class="narrow-label">Bar on a narrow screen</span>
      <div class="bottom-bar">
        <span v-for="(item, index) in navItems" :key="item.title" :class="{ on: index === 0 }">
          <MdiIcon :name="item.icon" :size="16" />
        </span>
        <span><MdiIcon name="cog" :size="16" /></span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.panel-preview {
  display: grid;
  grid-template: 34px 1fr / 66px 1fr;
  overflow: hidden;
  border-radius: 14px;
  background: var(--rc-page);
  color: var(--rc-ink);
  box-shadow: 0 0 0 6px #1d1d1f;
  font-size: 13px;
}

.top {
  grid-column: 1 / -1;
  display: flex;
  align-items: center;
  gap: 8px;
  padding-right: 12px;
  background: var(--rc-header);
}

.when {
  align-self: stretch;
  display: flex;
  align-items: center;
  padding: 0 18px;
  background: var(--rc-header-dark);
}

.stat {
  color: var(--rc-accent-soft);
}

.outside {
  color: var(--rc-blue);
}

.rail {
  display: flex;
  flex-direction: column;
  border-right: 1px solid var(--rc-nav-line);
  background: var(--rc-nav);
}

.nav {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  height: 54px;
  color: var(--rc-ink-soft);
  font-size: 10px;
  font-weight: 500;
}

.nav.on {
  color: var(--rc-accent);
}

.nav.settings {
  margin-top: auto;
}

.body {
  display: grid;
  grid-template-columns: 2fr 3fr;
  gap: 10px;
  min-width: 0;
  padding: 10px;
}

.column {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.panel,
.tile,
.pop-up {
  border: var(--rc-card-edge-width) solid var(--rc-card-edge);
  border-radius: var(--rc-card-corner);
  background: var(--rc-card);
}

.panel {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 12px;
}

.clock {
  font-size: 28px;
  font-weight: 300;
  line-height: 1;
}

.weather {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 18px;
}

.sun {
  color: var(--rc-p-yellow);
}

.soft {
  color: var(--rc-ink-soft);
}

.dim {
  color: var(--rc-ink-dim);
}

.track,
.slider {
  overflow: hidden;
  border-radius: 7px;
  background: var(--rc-track);
}

.track {
  height: 6px;
}

.track i,
.slider i {
  display: block;
  width: 60%;
  height: 100%;
  background: var(--rc-accent);
}

.playing {
  flex-flow: row wrap;
  align-items: center;
  gap: 8px;
}

.art,
.play {
  display: grid;
  flex: none;
  place-items: center;
}

.art {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: var(--rc-key);
  color: var(--rc-accent);
}

.song {
  min-width: 0;
}

.song small {
  display: block;
}

.play {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--rc-fill);
  color: var(--rc-fill-ink);
}

.playing .track {
  width: 100%;
}

.home {
  overflow: hidden;
  border-radius: var(--rc-card-corner);
  background: var(--rc-home);
  font-size: 11px;
}

.home-label {
  display: block;
  padding: 5px 12px 3px;
}

.home-strip {
  display: flex;
  gap: 12px;
  padding: 5px 12px;
  background: var(--rc-home-strip);
  color: var(--rc-ink-dark);
  font-weight: 600;
}

.tabs {
  display: flex;
  gap: 16px;
  color: var(--rc-ink-dim);
}

.tabs span {
  padding-bottom: 3px;
  border-bottom: 2px solid transparent;
}

.tabs .on {
  border-color: var(--rc-accent);
  color: var(--rc-ink);
  font-weight: 600;
}

.room {
  flex-direction: row;
  align-items: center;
  gap: 10px;
  padding: 7px 12px;
}

.room small {
  display: block;
}

.slider {
  width: 34%;
  height: 14px;
}

.slider i {
  background: var(--rc-p-yellow);
}

.switch {
  display: flex;
  width: 30px;
  height: 16px;
  padding: 2px;
  border-radius: 8px;
  background: var(--rc-key);
}

.switch::before {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: var(--rc-ink);
  content: '';
}

.switch.on {
  justify-content: flex-end;
  background: var(--rc-p-yellow);
}

.tiles {
  display: grid;
  flex: 1;
  grid-template-columns: 2fr 3fr;
  gap: 8px;
}

.tile {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.tile-head {
  padding: 4px 10px;
  background: var(--rc-card-header);
}

.tile-line {
  height: 2px;
  background: var(--rc-accent-soft);
}

.tile-in {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
}

.narrow {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 16px 0 0;
}

.narrow-label {
  color: var(--muted, #888);
  font-size: 11px;
}

.bottom-bar {
  display: flex;
  justify-content: space-between;
  width: 220px;
  overflow: hidden;
  border-top: 2px solid var(--rc-nav-line);
  border-radius: 0 0 8px 8px;
  background: var(--rc-nav);
  color: var(--rc-ink);
}

.bottom-bar span {
  display: grid;
  place-items: center;
  width: 44px;
  height: 28px;
}

.bottom-bar .on {
  background: var(--rc-nav-on);
}

/* In a narrow browser window the columns stack. */
@media (max-width: 700px) {
  .body {
    grid-template-columns: 1fr;
  }
}

/* A pop-up over the dimmed page. */
.behind {
  display: grid;
  place-items: center;
  padding: 8px;
  border-radius: var(--rc-card-corner);
  background: var(--rc-scrim);
}

.pop-up {
  width: 100%;
  padding: 7px 10px;
  font-size: 12px;
}

.badges {
  display: flex;
  gap: 5px;
  margin-top: 5px;
  font-size: 10px;
  font-weight: 600;
  text-align: center;
}

.badges span {
  flex: 1;
  padding: 2px 0;
  border-radius: 8px;
  color: var(--rc-key-on-ink);
}

.key {
  background: var(--rc-key-on);
}

.warn {
  background: var(--rc-warn);
}

/* White whatever the theme, as on the alarm panel's buttons. */
.badges .danger {
  background: var(--rc-danger);
  color: #fff;
}
</style>
