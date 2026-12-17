package com.jeremy.sampleplugin

import com.jeremy.ide.api.IdeContext
import com.jeremy.ide.api.IdePlugin

class HelloPlugin : IdePlugin {
    override val name: String = "Hello World Plugin"

    override fun onLoad(context: IdeContext) {
        context.log("Loaded $name successfully!")
        context.appendEditorText("\n// Injected by $name\n")
    }

    override fun onUnload() {}
}
