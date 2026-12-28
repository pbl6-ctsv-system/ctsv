import {type ComponentRef, useEffect, useRef, useState} from 'react';
import {
  ActivityIndicator, AppState, Image, Keyboard, KeyboardAvoidingView, Platform,
  Pressable, ScrollView, StyleSheet, Text, TextInput, View,
} from 'react-native';

type LoginProps = {
  busy: boolean;
  error: string;
  gated?: boolean;
  onLogin: (name: string, password: string, shared: string) => void;
};

export function Login({busy, error, onLogin, gated}: LoginProps) {
  const [shared, setShared] = useState('');
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [visible, setVisible] = useState(false);
  const [missing, setMissing] = useState('');
  const [focus, setFocus] = useState<'name' | 'password' | null>(null);
  const nameInput = useRef<ComponentRef<typeof TextInput>>(null);
  const passwordInput = useRef<ComponentRef<typeof TextInput>>(null);

  useEffect(() => {
    const subscription = AppState.addEventListener('change', state => {
      if (state !== 'active') setVisible(false);
    });
    return () => subscription.remove();
  }, []);

  function submit() {
    if (busy) return;
    if (gated && !shared) {
      setMissing('Hãy nhập mật khẩu chung.');
      return;
    }
    if (!name.trim() || !password) {
      setMissing(!name.trim() ? 'Hãy nhập tài khoản sinh viên.' : 'Hãy nhập mật khẩu.');
      (!name.trim() ? nameInput : passwordInput).current?.focus();
      return;
    }
    Keyboard.dismiss();
    setMissing('');
    setVisible(false);
    setPassword('');
    setShared('');
    onLogin(name.trim(), password, shared);
  }

  return (
    <KeyboardAvoidingView style={styles.screen} behavior={Platform.OS === 'ios' ? 'padding' : 'height'}>
      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled"
        keyboardDismissMode="on-drag" showsVerticalScrollIndicator={false}>
        <View style={styles.form}>
          <View style={styles.brand}>
            <Image source={require('../../assets/dut-logo.png')} style={styles.logo} resizeMode="contain"
              accessible={false}/>
            <View style={styles.school}>
              <Text style={styles.university}>ĐẠI HỌC ĐÀ NẴNG</Text>
              <Text style={styles.faculty}>Trường Đại học Bách khoa</Text>
            </View>
          </View>

          <Text accessibilityRole="header" style={styles.title}>Đăng nhập</Text>
          <Text style={styles.subtitle}>Cổng Công tác sinh viên</Text>

          {gated && <>
            <Text style={styles.label}>Mật khẩu chung</Text>
            <TextInput accessibilityLabel="Mật khẩu chung" secureTextEntry autoCapitalize="none"
              autoComplete="off" autoCorrect={false} style={[styles.field, styles.input]}
              editable={!busy} value={shared} onChangeText={setShared}/>
          </>}
          <Text style={styles.label}>Tài khoản</Text>
          <TextInput ref={nameInput} accessibilityLabel="Tài khoản" placeholder="Nhập tài khoản trường"
            placeholderTextColor="#64768C" style={[styles.field, styles.input, focus === 'name' && styles.focus]}
            autoCapitalize="none" autoCorrect={false} autoComplete="off" importantForAutofill="no"
            returnKeyType="next" submitBehavior="submit" editable={!busy} value={name}
            onChangeText={text => {setName(text); setMissing('');}}
            onFocus={() => setFocus('name')} onBlur={() => setFocus(null)}
            onSubmitEditing={() => passwordInput.current?.focus()}/>

          <Text style={styles.label}>Mật khẩu</Text>
          <View style={[styles.field, styles.passwordRow, focus === 'password' && styles.focus]}>
            <TextInput ref={passwordInput} accessibilityLabel="Mật khẩu" placeholder="Nhập mật khẩu"
              placeholderTextColor="#64768C" style={[styles.input, styles.password]}
              autoCapitalize="none" autoCorrect={false} autoComplete="off" importantForAutofill="no"
              secureTextEntry={!visible} returnKeyType="go" editable={!busy} value={password}
              onChangeText={text => {setPassword(text); setMissing('');}}
              onFocus={() => setFocus('password')} onBlur={() => setFocus(null)}
              onSubmitEditing={submit}/>
            <Pressable accessibilityRole="button" accessibilityLabel={visible ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
              style={styles.toggle} disabled={busy} onPress={() => setVisible(value => !value)}>
              <Text style={styles.toggleText}>{visible ? 'Ẩn' : 'Hiện'}</Text>
            </Pressable>
          </View>

          {!!(missing || error) && <Text accessibilityRole="alert" accessibilityLiveRegion="polite"
            style={styles.error}>{missing || error}</Text>}
          <Pressable accessibilityRole="button" accessibilityState={{busy, disabled: busy}} disabled={busy}
            onPress={submit} style={({pressed}) => [styles.submit, pressed && styles.pressed, busy && styles.busy]}>
            {busy && <ActivityIndicator color="#FFFFFF"/>}
            <Text style={styles.submitText}>{busy ? 'Đang đăng nhập…' : 'Đăng nhập'}</Text>
          </Pressable>
          <Text style={styles.help}>Quên mật khẩu? Liên hệ Phòng Công tác sinh viên để được hỗ trợ.</Text>
        </View>
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

const styles = StyleSheet.create({
  screen: {flex: 1, backgroundColor: '#F5F7FB'},
  content: {flexGrow: 1, justifyContent: 'center', paddingHorizontal: 26, paddingVertical: 32},
  form: {width: '100%', maxWidth: 440, alignSelf: 'center'},
  brand: {flexDirection: 'row', alignItems: 'center', gap: 13, marginBottom: 42},
  logo: {width: 58, height: 58},
  school: {flex: 1, gap: 3},
  university: {fontWeight: '600', letterSpacing: 1, fontSize: 12, color: '#415C7C'},
  faculty: {fontSize: 17, lineHeight: 23, fontWeight: '700', color: '#142C48'},
  title: {fontSize: 32, lineHeight: 42, fontWeight: '700', color: '#142C48'},
  subtitle: {fontSize: 16, lineHeight: 23, color: '#50647D', marginTop: 4, marginBottom: 10},
  label: {fontSize: 15, fontWeight: '600', lineHeight: 21, color: '#142C48', marginTop: 20, marginBottom: 8},
  field: {borderWidth: 1.5, borderColor: '#B9C7D9', borderRadius: 12, backgroundColor: '#FFFFFF'},
  focus: {borderColor: '#1456AA'},
  input: {minHeight: 54, color: '#142C48', fontSize: 16, paddingHorizontal: 15, paddingVertical: 13},
  passwordRow: {flexDirection: 'row', alignItems: 'center'},
  password: {flex: 1, paddingRight: 0},
  toggle: {minHeight: 48, minWidth: 60, alignItems: 'center', justifyContent: 'center', paddingHorizontal: 12},
  toggleText: {color: '#1456AA', fontWeight: '600', fontSize: 15},
  error: {fontSize: 14, lineHeight: 21, color: '#A1272C', marginTop: 12},
  submit: {marginTop: 26, borderRadius: 12, minHeight: 54, padding: 14, gap: 10, flexDirection: 'row',
    alignItems: 'center', justifyContent: 'center', backgroundColor: '#1456AA'},
  submitText: {color: '#FFFFFF', fontSize: 16, fontWeight: '700', flexShrink: 1},
  pressed: {backgroundColor: '#0B4288'},
  busy: {backgroundColor: '#416A9A'},
  help: {color: '#52677E', textAlign: 'center', marginTop: 24, fontSize: 14, lineHeight: 21},
});
