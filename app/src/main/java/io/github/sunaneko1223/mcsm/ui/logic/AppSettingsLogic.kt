package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.Pc

object AppSettingsLogic {
    /** 「確認が必要なこと」は、オーナーの PC が 1 台でもあるときだけ出す(許可待ちを受けられるのはオーナーだけ)。 */
    fun showApprovalToggle(pcs: List<Pc>) = pcs.any { it.owner }
}
