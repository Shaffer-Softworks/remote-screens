package tech.shaffersoftworks.remotescreens.server.render.panels.alarm

import tech.shaffersoftworks.remotescreens.server.render.Vars

/** Whether dot [index] of the alarm page's pin row is lit, as a visibility: `t.e:<entity>.dot.<index>`. */
fun alarmDotVar(entityId: String, index: Int): String = Vars.tile("e:$entityId", "dot.$index")
