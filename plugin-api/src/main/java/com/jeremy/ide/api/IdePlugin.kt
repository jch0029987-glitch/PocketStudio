package com.jeremy.ide.api

interface IdeContext {
    fun appendEditorText(text: String)
    fun log(message: String)
}

interface IdePlugin {
    val name: String
    fun onLoad(context: IdeContext)
    fun onUnload()
}
