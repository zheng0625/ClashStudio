package studio.clash.android

import androidx.compose.runtime.*
import kotlinx.coroutines.*

// Main-thread owner. A stop supersedes the active operation and waits for its IO to finish.
internal class OperationGate(private val scope:CoroutineScope) {
    private var owner:Job?=null
    var label by mutableStateOf("")
        private set
    var stopping=false
        private set

    fun submit(name:String,stop:Boolean=false,action:suspend CoroutineScope.()->Unit):Boolean {
        val prior=owner
        if(stopping || (prior!=null && !stop))return false
        val next=scope.launch(start=CoroutineStart.LAZY) {
            try {
                prior?.cancelAndJoin()
                ensureActive()
                action()
            } finally {
                if(owner===coroutineContext[Job]){
                    owner=null
                    label=""
                    stopping=false
                }
            }
        }
        owner=next
        label=name
        stopping=stop
        next.start()
        return true
    }
}
