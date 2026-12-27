const {withMainApplication,withGradleProperties} = require('expo/config-plugins');

function disableInspector(properties) {
  const key = 'EX_DEV_CLIENT_NETWORK_INSPECTOR';
  return [...properties.filter(entry => entry.key !== key), {type:'property',key,value:'false'}];
}

// Expo Fetch uses the RN provider. Retrying a consumed refresh cookie revokes the session.
function configureNetwork(source) {
  const anchor = 'loadReactNative(this)';
  const policy = `com.facebook.react.modules.network.OkHttpClientProvider.setOkHttpClientFactory {
      com.facebook.react.modules.network.OkHttpClientProvider.createClientBuilder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    }`;
  if (source.includes(policy)) return source;
  if (!source.includes(anchor) || source.includes('setOkHttpClientFactory')) {
    throw new Error('Kiểm tra cấu hình OkHttp trong MainApplication');
  }
  return source.replace(anchor, policy + '\n    ' + anchor);
}

module.exports = config => {
  config = withGradleProperties(config, result => {
    result.modResults = disableInspector(result.modResults);
    return result;
  });
  return withMainApplication(config, result => {
    result.modResults.contents = configureNetwork(result.modResults.contents);
    return result;
  });
};
module.exports.configureNetwork = configureNetwork;
module.exports.disableInspector = disableInspector;
