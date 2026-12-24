# Política de privacidade

Se houver diferença entre esta tradução e o texto em inglês, vale o texto em inglês.

Hed Recorder, da Solvaris. Última alteração: 24 de dezembro de 2026.

[English](../../PRIVACY.md)

**Em resumo:** não recebemos nada de você. O Hed não tem conta, servidor nosso, anúncios, ferramentas de análise de uso nem relatórios automáticos de falhas. As gravações ficam no seu celular, a menos que você as envie para algum lugar.

## O que fica guardado no seu celular

- Gravações, transcrições, resumos, títulos, etiquetas e configurações, no armazenamento privado do app.
- Uma segunda cópia de cada gravação na pasta `Recordings/Hed`, para que ela continue existindo se o app for removido. Essa cópia também contém o título, as etiquetas, a pasta, os marcadores e as notas, a transcrição, o resumo e os textos criados a partir deles. Ela não é criptografada, e outros apps com permissão para ler arquivos de áudio podem lê-la. Você pode mudar o local dela ou desativá-la em "Settings".
- As gravações que você bloqueia são criptografadas no celular e não têm essa cópia.
- As características da voz das pessoas, somente se você ativar o reconhecimento de quem está falando. São informações biométricas. Apagar uma gravação também apaga o que foi aprendido com ela, e desativar o recurso apaga todas essas informações do celular.

## O que pode sair do celular, e só quando você escolhe

| O quê | Para onde | Quando |
|---|---|---|
| Som e texto | O seu próprio computador em casa | Depois que você faz o pareamento escaneando um código. A conexão é criptografada |
| Um backup | O seu computador ou uma pasta que você escolher | Depois que você ativa o backup. Criptografado por padrão. As características da voz das pessoas só são incluídas se você pedir isso separadamente |
| Um backup criptografado | Um serviço que você escolher: Dropbox, Google Drive, Nextcloud ou outro servidor WebDAV, ou armazenamento S3 como Backblaze B2, Cloudflare R2, Wasabi, Amazon S3 ou o seu próprio servidor | Depois que você o adiciona em "Settings". Nada é enviado para lá sem criptografia. As características da voz das pessoas só são incluídas se você pedir isso separadamente |
| Tudo o que o Hed guarda | O seu celular novo | Quando você usa a função de transferência do próprio Android para mudar para um celular novo, se ela incluir o Hed. O Hed não criptografa essa transferência, mas as gravações bloqueadas continuam criptografadas |
| Som ou texto, sem criptografia | Uma pasta que você escolher para uma regra | Cada vez que essa regra é executada, sem que você toque em nada |
| Uma gravação ou um texto | Um app que você escolher | Quando você toca em "Share" ou "Export" |
| Texto sobre uma gravação, nunca som | Um endereço da web que você aprovou para uma regra | Quando uma regra que usa o endereço é executada. Você vê um exemplo do que será enviado antes de aprovar |
| Um pedido de arquivo | GitHub | Quando você toca para baixar um modelo |
| Um pedido da lista de versões | GitHub | Quando você toca para verificar se há atualização |

Nos dois últimos casos, nada sobre você ou suas gravações é enviado. Como qualquer site, o GitHub vê o seu endereço IP. Vale a política do próprio GitHub: https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Um serviço que guarda o seu backup recebe os seus dados de acesso a ele e arquivos criptografados, que só a sua chave de recuperação abre. Ele não consegue ver o que há neles, mas vê quantos são, o tamanho deles, quando chegam e o endereço IP do seu celular. Quando você adiciona ou testa um lugar, o Hed também envia para lá um arquivo de teste minúsculo, sem nada sobre você, e o apaga. Vale a política do próprio serviço. O Dropbox e o Google Drive só existem nas versões do Hed compiladas com eles.

Em "Settings" há uma lista do que o Hed enviou pela rede: para o seu computador, para os serviços que guardam o seu backup e para os endereços das regras. Compartilhamentos, exportações, arquivos de teste e arquivos que uma regra ou um backup grava em uma pasta não aparecem nela. O próprio Android pode mostrar ou guardar algumas coisas, como notificações, de acordo com as configurações dele.

## Permissões

- **Microfone:** para gravar, para um teste de três segundos antes de uma gravação, quando você pede, e para a gravação retroativa ("Look-back recording"), somente enquanto você a mantém ativada. Nesse modo, o microfone fica aberto e o Hed mantém no máximo os últimos cinco minutos, somente na memória RAM. Eles entram na próxima gravação, seja ela iniciada por você ou por uma das suas regras; caso contrário, são descartados. O Hed mostra uma notificação enquanto grava e enquanto a gravação retroativa está ativada, a menos que você tenha desativado as notificações dele.
- **Notificações:** para mostrar que a gravação está em andamento e para interrompê-la.
- **Impressão digital ou código de desbloqueio do celular:** para abrir o que você bloqueou. O Hed nunca os vê, só recebe um "sim" ou "não" do Android.
- **Internet e rede local:** somente para o que está na tabela acima.
- **Arquivos de áudio:** somente se você pedir para trazer de volta gravações de uma instalação anterior.
- **Calendário, Bluetooth, alarmes exatos:** somente se você criar uma regra que precise deles.

## Outras pessoas nas suas gravações

Você decide o que gravar e o que fazer com a gravação, e é responsável por cumprir a lei do lugar onde está. Não temos acesso às suas gravações, então não podemos abrir, alterar nem apagar gravações a pedido de ninguém.

## Como apagar

Quando você apaga uma gravação, ela vai para a lixeira por 30 dias. Se preferir, você pode apagá-la definitivamente na hora. Quando ela é apagada definitivamente, a cópia dela em `Recordings/Hed` também é apagada. O próximo backup a apaga de todos os lugares em que o backup está ativado. Um lugar que você desativou ou substituiu mantém o que já tem até que você apague lá. No seu próprio computador, um arquivo de backup apagado fica mais 30 dias em uma pasta chamada `removed`. Um serviço também pode manter por algum tempo os arquivos apagados, de acordo com as configurações dele. Os arquivos que você compartilhou ou exportou continuam onde estão.

Remover o app apaga tudo o que está nele. As cópias em `Recordings/Hed` e os seus backups continuam existindo até você apagá-los.

## Alterações e contato

As alterações nesta política aparecem no histórico deste arquivo. Dúvidas: https://github.com/solvaris-studio/hed-recorder/issues. As issues são públicas, então não inclua informações privadas.
