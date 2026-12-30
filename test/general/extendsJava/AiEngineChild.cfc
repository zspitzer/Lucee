component extends="java:lucee.runtime.ai.AIEngineSupport" {


	// Serves the abstract methods AIEngineSupport leaves open on the AIEngine interface.
	// createSession is the typed-param case: the base's final 1-arg overload calls the 6-arg,
	// which is the slot the generator must bridge with the declared signature. The 0-arg getters
	// are stubbed so the proxy instantiates exactly like a real engine child.
	function createSession( initialMessage, history, limit, temp, connectTimeout, socketTimeout ) {
	}

	function getModels() {
		return [];
	}

	function getLabel() {
		return "ai-child";
	}

	function getModel() {
		return "ai-child-1";
	}

	function getSocketTimeout() {
		return -1;
	}

	function getConnectTimeout() {
		return -1;
	}

	function getConversationSizeLimit() {
		return -1;
	}

	function getTemperature() {
		return -1;
	}

}