
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.text.SimpleDateFormat;
import java.util.Date;
import javax.swing.*;

/**
 *
 * @author diogo
 */
public class Cliente extends JFrame{

    //socket pra falar com o servidor
    DatagramSocket socket;
    InetAddress ipServidor;
    String idCliente;

    //estancias da tela
    DefaultListModel<String> modelo = new DefaultListModel<>();
    JList<String> lista = new JList<>(modelo);
    JButton btUpload = new JButton("Upload");
    JButton btDownload = new JButton("Download");
    JProgressBar barra = new JProgressBar(0, 100);
    JTextArea areaMensagens = new JTextArea(8, 40);

    //monta a tela se registra no servidor e comeca a escutar
    public Cliente(String ip) throws IOException{
        super("Cliente - Servidor de Arquivos");
        ipServidor = InetAddress.getByName(ip);
        //id do cliente: usuario@nome do pc
        idCliente = System.getProperty("user.name") + "@" + InetAddress.getLocalHost().getHostName();

        //tela

        JPanel botoes = new JPanel();
        botoes.add(btUpload);
        botoes.add(btDownload);
        JScrollPane painelLista = new JScrollPane(lista);
        painelLista.setBorder(BorderFactory.createTitledBorder("Arquivos no servidor"));
        barra.setStringPainted(true);
        areaMensagens.setEditable(false);
        JPanel baixo = new JPanel(new BorderLayout());
        baixo.add(barra, BorderLayout.NORTH);
        baixo.add(new JScrollPane(areaMensagens), BorderLayout.CENTER);
        add(botoes, BorderLayout.NORTH);
        add(painelLista, BorderLayout.CENTER);
        add(baixo, BorderLayout.SOUTH);
        btUpload.addActionListener(new ActionListener(){
            public void actionPerformed(ActionEvent e){
                upload();
            }
        });
        btDownload.addActionListener(new ActionListener(){
            public void actionPerformed(ActionEvent e){
                download();
            }
        });
        setSize(450, 450);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        setVisible(true);

        //abre o socket numa porta livre
        socket = new DatagramSocket();
        mensagem("Conectando em " + ip + "...");

        //REGISTER: manda e espera o ACK por ate 3s
        enviarControle("REGISTER|" + idCliente);
        socket.setSoTimeout(3000);
        try{
            socket.receive(new DatagramPacket(new byte[100], 100));
            mensagem("conectado ao servidor " + ip);
            enviarControle("LIST");
        }catch(SocketTimeoutException e){
            mensagem("servidor indisponivel");
        }
        socket.setSoTimeout(0);

        //thread que fica escutando o servidor em List e update_list
        new Thread(){
            public void run(){
                byte[] buffer = new byte[Protocolo.TAM_BUFFER];
                while(true){
                    try{
                        DatagramPacket pacote = new DatagramPacket(buffer, buffer.length);
                        socket.receive(pacote);//BLOQUEANTE
                        String texto = Protocolo.cabecalho(pacote);
                        //ve qual mensagem chegou e atualiza a lista
                        if(texto.startsWith("LIST")){
                            atualizarLista(texto);
                        }else if(texto.startsWith("UPDATE_LIST")){
                            atualizarLista(texto);
                            mensagem("Lista de arquivos atualizada");
                        }
                    }catch(IOException e){
                        System.out.println("Erro ao receber: " + e.getMessage());
                    }
                }
            }
        }.start();
    }

    //manda uma mensagem pro servidor na porta 1500
    void enviarControle(String texto){
        try{
            byte[] dados = Protocolo.montar(texto);
            socket.send(new DatagramPacket(dados, dados.length, ipServidor, Protocolo.PORTA));
        }catch(IOException e){
            System.out.println("Erro ao enviar: " + e.getMessage());
        }
    }

    //acao do botao upload
    void upload(){
        JFileChooser escolha = new JFileChooser();
        if(escolha.showOpenDialog(this) == JFileChooser.APPROVE_OPTION){
            File arquivo = escolha.getSelectedFile();
            new Thread(){
                public void run(){
                    fazerUpload(arquivo);
                }
            }.start();
        }
    }

    //acao do botao download
    void download(){
        String nome = lista.getSelectedValue();
        if(nome == null){
            mensagem("Selecione um arquivo na lista");
            return;
        }
        new Thread(){
            public void run(){
                fazerDownload(nome);
            }
        }.start();
    }

    // realizacao do upload
    void fazerUpload(File arquivo){
        travarBotoes(true);
        try{
            DatagramSocket sock = new DatagramSocket();
            Transferencia t = novaTransferencia(sock);
            long tamanho = arquivo.length();
            int nFragmentos = Protocolo.numFragmentos(tamanho);
            mensagem("enviando " + arquivo.getName() + " (" + tamanho + " bytes, " + nFragmentos + " fragmentos)");

            //pede o upload pro servidor
            String pedido = "UPLOAD|" + arquivo.getName() + "|" + tamanho + "|" + nFragmentos + "|" + Protocolo.md5(arquivo);
            String resposta = t.enviarConfiavel(Protocolo.montar(pedido), "ACK|UPLOAD", "UPLOAD");
            if(resposta.startsWith("ERROR")){
                mensagem("Upload recusado: " + resposta);
            }else{
                //resposta do server
                String[] campos = resposta.split("\\|");
                t.id = Integer.parseInt(campos[2]);
                t.porta = Integer.parseInt(campos[3]);
                //manda o arquivo pra porta que o servidor abriu
                t.enviarArquivo(arquivo, nFragmentos);
                mensagem("Upload concluido: " + arquivo.getName());
            }
            sock.close();
        }catch(IOException e){
            mensagem("Conexao com o servidor perdida! Falha no upload: " + e.getMessage());
        }
        travarBotoes(false);
    }

    //realizacao do download
    void fazerDownload(String nome){
        travarBotoes(true);
        File pastaDownloads = new File("downloads");
        pastaDownloads.mkdirs();
        File destino = new File(pastaDownloads, nome);
        try{
            DatagramSocket sock = new DatagramSocket();
            Transferencia t = novaTransferencia(sock);
            mensagem("Baixando " + nome + "...");
            String resposta = t.enviarConfiavel(Protocolo.montar("DOWNLOAD|" + nome), "META", "DOWNLOAD");
            if(resposta.startsWith("ERROR")){
                mensagem("Erro no download: " + resposta);
            }else{
                //resposta do server quando faz download
                String[] meta = resposta.split("\\|");
                t.id = Integer.parseInt(meta[1]);
                t.porta = Integer.parseInt(meta[6]);
                //recebe o arquivo e confere o hash md5 dele
                if(t.receberArquivo(destino, Integer.parseInt(meta[4]), meta[5], "ACK|" + t.id + "|META")){
                    mensagem("download concluido: " + destino.getAbsolutePath());
                }else{
                    destino.delete();
                    mensagem("erro no download");
                }
            }
            sock.close();
        }catch(IOException e){
            destino.delete();
            mensagem("conexao com o servidor perdida." + e.getMessage());
        }
        travarBotoes(false);
    }

    //transferencia que atualiza a barra de progresso
    Transferencia novaTransferencia(DatagramSocket sock){
        return new Transferencia(sock, ipServidor, Protocolo.PORTA, 0){
            protected void progresso(int atual, int total){
                barra.setValue(atual * 100 / total);
            }
        };
    }

    //coloca os nomes que vieram do servidor na lista da tela
    void atualizarLista(String texto){
        String[] campos = texto.split("\\|");
        SwingUtilities.invokeLater(new Runnable(){
            public void run(){
                modelo.clear();
                for(int i = 1; i < campos.length; i++){
                    modelo.addElement(campos[i]);
                }
            }
        });
    }

    //bloqueia os botoes durante o down ou upload
    void travarBotoes(boolean travar){
        btUpload.setEnabled(!travar);
        btDownload.setEnabled(!travar);
        if(travar){
            barra.setValue(0);
        }
    }

    //escreve na area do status a hora
    void mensagem(String texto){
        String hora = new SimpleDateFormat("HH:mm:ss").format(new Date());
        areaMensagens.append("[" + hora + "] " + texto + "\n");
        areaMensagens.setCaretPosition(areaMensagens.getDocument().getLength());
    }


    //pede o ip do servidor e abre a janela
    public static void main(String[] args) {
        String ip = JOptionPane.showInputDialog("IP do servidor:", "127.0.0.1");
        if(ip == null){
            return;
        }
        try{
            new Cliente(ip.trim());
        }catch(IOException e){
            JOptionPane.showMessageDialog(null, "Erro ao iniciar o cliente: " + e.getMessage());
        }
    }
}
